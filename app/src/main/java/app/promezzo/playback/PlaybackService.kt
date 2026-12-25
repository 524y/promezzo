package app.promezzo.playback

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.promezzo.MainActivity
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.dsp.CurveHold
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.library.Library
import app.promezzo.queue.QueueRecorder
import app.promezzo.queue.QueueStore
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch

/**
 * 再生を担当するサービス。画面を閉じても再生を続け、通知・ロック画面・Bluetooth ヘッドホンの
 * ボタンからの操作を MediaSession 経由で受け付ける。
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()
    private var curveCoordinator: CurveCoordinator? = null
    private var queueRecorder: QueueRecorder? = null
    private var waitLock: WakeWaitLock? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        DspController.init(this)
        AnalysisRepository.init(this)
        QueueStore.init(this)
        val player = ExoPlayer.Builder(this, ProcessingRenderersFactory(this, DspController.chain))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            // ヘッドホンの接続が切れたら一時停止する（スピーカーから突然音が出るのを防ぐ）
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            // 曲線ができるのを待つ間（最大 CurveHold.LIMIT_MS）、再生中のまま位置が進まないことがある。
            // 既定の 10 秒では「再生が止まっている」というエラーになるので延ばす
            .setStuckPlayingDetectionTimeoutMs((CurveHold.LIMIT_MS * 2).toInt())
            .build()
        val lock = WakeWaitLock(this).also { waitLock = it }
        val sessionPlayer = CurveWaitingPlayer(player, DspController.chain, scope, lock, DeviceOutputs(this))
        val mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setCallback(Callback(this, scope))
            .setSessionActivity(openAppIntent())
            .setMediaButtonPreferences(listOf(LevelButton.of(DspController.settings.value.level)))
            .build()
            .also { session = it }
        // 画面とパネルのどちらで強さを変えても、パネルのボタンに反映する
        scope.launch {
            DspController.settings.collect {
                mediaSession.setMediaButtonPreferences(listOf(LevelButton.of(it.level)))
            }
        }
        curveCoordinator = CurveCoordinator(player, DspController.chain, scope).also {
            it.start()
            sessionPlayer.canAnalyze = it::canAnalyze
        }
        queueRecorder = QueueRecorder(player, scope).also { it.start() }
        // 次の曲に進んだときに、ゲイン曲線がなければ待つよう、sessionPlayer を操作する
        sessionPlayer.addListener(FailedTrackSkipper(sessionPlayer))
    }

    /** 通知とロック画面の再生パネルを押したときに、アプリの画面を開く。 */
    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        curveCoordinator?.stop()
        curveCoordinator = null
        queueRecorder?.stop()
        queueRecorder = null
        scope.cancel()
        waitLock?.release()
        waitLock = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private class WakeWaitLock(context: Context) : CurveWaitingPlayer.WaitLock {
        private val lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "promezzo:curve-wait")
            .apply { setReferenceCounted(false) }

        override fun acquire(timeoutMs: Long) = lock.acquire(timeoutMs)
        override fun release() {
            if (lock.isHeld) lock.release()
        }
    }

    private class DeviceOutputs(context: Context) : CurveWaitingPlayer.AudioOutputs {
        private val audioManager = context.getSystemService(AudioManager::class.java)

        override fun hasExternalOutput(): Boolean =
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type !in BUILT_IN }

        private companion object {
            /** 端末に内蔵されているか、音楽の出力先にならないもの */
            val BUILT_IN = setOf(
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
                AudioDeviceInfo.TYPE_TELEPHONY,
                AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
            )
        }
    }

    private class Callback(private val context: Context, private val scope: CoroutineScope) : MediaSession.Callback {

        /** 強さを切り替えるコマンドは、システム（パネル）と自分のアプリにだけ許可する。 */
        @OptIn(UnstableApi::class)
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> {
            val default = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
            if (!controller.isTrusted) return Futures.immediateFuture(default)
            val commands = default.availableSessionCommands.buildUpon().add(LevelButton.COMMAND).build()
            return Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(commands)
                    .build(),
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand != LevelButton.COMMAND) return super.onCustomCommand(session, controller, customCommand, args)
            val settings = DspController.settings.value
            DspController.update(context, settings.withLevel(ProcessingLevel.next(settings.level)))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /**
         * キューが空のときに再生の操作（イヤホンのボタンなど）が届いたら、前回の再生キューを戻して再生する。
         * 画面がキューを戻す（MainViewModel.restoreQueue）前に操作が届くことがあるため。戻すキューがなければ、何も再生しない。
         */
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val saved = QueueStore.load() ?: throw IllegalStateException("前回の再生キューがない")
            val restored = saved.toMediaItems(Library.load(context).tracksById)
            // ライブラリを読み込んでいる間に、画面がキューを戻したか、ユーザーが曲を選んだときは、そのキューを使う
            mediaSession.player.currentItems()
                ?: restored
                ?: throw IllegalStateException("前回の再生キューの曲が残っていない")
        }

        @OptIn(UnstableApi::class)
        private fun Player.currentItems(): MediaSession.MediaItemsWithStartPosition? {
            if (mediaItemCount == 0) return null
            val items = (0 until mediaItemCount).map(::getMediaItemAt)
            return MediaSession.MediaItemsWithStartPosition(items, currentMediaItemIndex, currentPosition)
        }

        /**
         * コントローラーから受け取った MediaItem には再生用の URI が含まれないことがあるため、
         * mediaId（MediaStore の ID）から content URI を組み立て直す。
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val id = item.mediaId.toLongOrNull() ?: return@map item
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
                    id,
                )
                item.buildUpon().setUri(uri).build()
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }
}

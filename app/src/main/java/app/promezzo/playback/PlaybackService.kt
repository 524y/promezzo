package app.promezzo.playback

import android.content.ContentUris
import android.content.Intent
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
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.resume.ResumeRecorder
import app.promezzo.resume.ResumeStore
import app.promezzo.widget.NowPlayingWidget
import app.promezzo.widget.WidgetState
import com.google.common.util.concurrent.Futures
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.google.common.util.concurrent.ListenableFuture

/**
 * 再生を担当するサービス。画面を閉じても再生を続け、通知・ロック画面・Bluetooth ヘッドホンの
 * ボタンからの操作を MediaSession 経由で受け付ける。
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()
    private var curveCoordinator: CurveCoordinator? = null
    private var resumeRecorder: ResumeRecorder? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        DspController.init(this)
        AnalysisRepository.init(this)
        ResumeStore.init(this)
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
            .build()
        val sessionPlayer = GainResettingPlayer(player, DspController.chain, scope)
        session = MediaSession.Builder(this, sessionPlayer)
            .setCallback(Callback())
            .build()
        curveCoordinator = CurveCoordinator(player, DspController.chain, scope).also {
            it.start()
            sessionPlayer.curveCoordinator = it
        }
        resumeRecorder = ResumeRecorder(player, scope).also { it.start() }

        // ウィジェットの表示を、再生の状態とプリセットの変化に合わせて更新する
        PlaybackService.player = sessionPlayer
        sessionPlayer.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) =
                NowPlayingWidget.onStateChanged(this@PlaybackService, WidgetState.of(sessionPlayer))
        })
        scope.launch { DspController.settings.collect { NowPlayingWidget.refresh(this@PlaybackService) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        player = null
        NowPlayingWidget.onStateChanged(this, WidgetState())
        curveCoordinator?.stop()
        curveCoordinator = null
        resumeRecorder?.stop()
        resumeRecorder = null
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        /**
         * 再生中のサービスの Player（ウィジェットの操作に使う）。サービスが動いていなければ null。
         * メインスレッドからだけ触る。
         */
        var player: Player? = null
            private set
    }

    /**
     * コントローラーから受け取った MediaItem には再生用の URI が含まれないことがあるため、
     * mediaId（MediaStore の ID）から content URI を組み立て直す。
     */
    private class Callback : MediaSession.Callback {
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

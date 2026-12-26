package app.promezzo.playback

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.promezzo.MainActivity
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.browse.BrowseTree
import app.promezzo.browse.LibraryBrowser
import app.promezzo.dsp.CurveHold
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.library.Library
import app.promezzo.library.LibraryStore
import app.promezzo.queue.QueueRecorder
import app.promezzo.queue.QueueStore
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch

/**
 * 再生を担当するサービス。画面を閉じても再生を続け、通知・ロック画面・Bluetooth ヘッドホンの
 * ボタンからの操作を MediaSession 経由で受け付ける。Android Auto には、曲を選ぶための一覧も渡す（[LibraryBrowser]）。
 */
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private val scope = MainScope()
    private var curveCoordinator: CurveCoordinator? = null
    private var queueRecorder: QueueRecorder? = null
    private var waitLock: WakeWaitLock? = null
    private var levelBadge: LevelBadge? = null
    private var browser: LibraryBrowser? = null

    /** 通知のボタンと車の一覧に使った文言の言語 */
    private var language: Locale? = null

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
        val browser = LibraryBrowser(this).also { this.browser = it }
        language = Library.languageOf(this)
        val mediaSession = MediaLibrarySession.Builder(this, sessionPlayer, Callback(this, scope, browser))
            .setSessionActivity(openAppIntent())
            .setMediaButtonPreferences(listOf(LevelButton.of(this, DspController.settings.value.level)))
            .build()
            .also { session = it }
        // 画面とパネルのどちらで強さを変えても、パネルのボタンに反映する
        scope.launch {
            DspController.settings.collect {
                mediaSession.setMediaButtonPreferences(listOf(LevelButton.of(this@PlaybackService, it.level)))
            }
        }
        // 車の画面で開いた一覧を、曲の追加・削除と、曲を読み込む権限の許可に合わせて更新する
        scope.launch {
            LibraryStore.library.filterNotNull().collect { library ->
                browser.outdated(library).forEach { mediaSession.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
            }
        }
        curveCoordinator = CurveCoordinator(player, DspController.chain, scope).also {
            it.start()
            sessionPlayer.canAnalyze = it::canAnalyze
        }
        queueRecorder = QueueRecorder(player, scope).also { it.start() }
        levelBadge = LevelBadge(this, player, sessionPlayer, scope).also { it.start() }
        // 次の曲に進んだときに、ゲイン曲線がなければ待つよう、sessionPlayer を操作する
        sessionPlayer.addListener(FailedTrackSkipper(sessionPlayer))
    }

    /** 画面の言語が変わったら、通知のボタンの名前と、車の画面で開いた一覧を新しい言語にする。 */
    @OptIn(UnstableApi::class)
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = Library.languageOf(this)
        if (current == language) return
        language = current
        val session = session ?: return
        session.setMediaButtonPreferences(listOf(LevelButton.of(this, DspController.settings.value.level)))
        scope.launch {
            // 作曲家の名前と並び順も言語で変わる。曲のほうは、変わったライブラリを受け取る処理が更新を知らせる
            if (LibraryStore.hasPermission(this@PlaybackService)) LibraryStore.refresh(this@PlaybackService)
            (browser?.opened().orEmpty() + BrowseTree.ROOT).distinct()
                .forEach { session.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
        }
    }

    /** 通知とロック画面の再生パネルを押したときに、アプリの画面を開く。 */
    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        curveCoordinator?.stop()
        curveCoordinator = null
        browser = null
        queueRecorder?.stop()
        queueRecorder = null
        levelBadge?.stop()
        levelBadge = null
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

    private companion object {
        const val TAG = "PlaybackService"

        /** 音声での再生の依頼を送ってくるアプリ（Gemini と Google アシスタント） */
        const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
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

    private class Callback(
        private val context: Context,
        private val scope: CoroutineScope,
        private val browser: LibraryBrowser,
    ) : MediaLibrarySession.Callback {

        /**
         * 一覧を読むコマンドと強さを切り替えるコマンドは、システム（パネルなど）、自分のアプリ、Android Auto にだけ許可する。
         * Media3 の既定では、信頼できないコントローラーも一覧を読める。
         *
         * Google アプリ（Gemini）には、音声で曲を再生できるように、再生の操作だけを許可する。promezzo からは Google アプリが
         * 見えず（パッケージの公開範囲）、信頼できないと判定されるため。許可がないと、Media3 は再生の依頼を知らせずに無視する。
         */
        @OptIn(UnstableApi::class)
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> {
            Log.i(TAG, "コントローラーの接続：${controller.packageName}（信頼 ${controller.isTrusted}）")
            val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (controller.isTrusted || isAndroidAuto(session, controller)) {
                result
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                            // 検索には対応していない（許可すると、車の画面に検索のボタンが出る）
                            .remove(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH)
                            .remove(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT)
                            .add(LevelButton.COMMAND)
                            .build(),
                    )
                    .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            } else {
                result.setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_SESSION_COMMANDS)
                if (controller.packageName == GOOGLE_APP && controller.isPackageNameVerified) {
                    result.setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                }
            }
            return Futures.immediateFuture(result.build())
        }

        /** isAutoCompanionController はパッケージ名を比べるだけなので、名前が本物かも確かめる。 */
        @OptIn(UnstableApi::class)
        private fun isAndroidAuto(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
            session.isAutoCompanionController(controller) && controller.isPackageNameVerified

        /**
         * 一覧の最上位の項目。Media3 は結果が出るまで相手のスレッドを止めるので、ライブラリの読み込みを待たずに返す。
         * 車が接続したときは、曲の追加・削除を反映するために裏で読み直す（変わったら、開いている一覧を更新する）。
         */
        @OptIn(UnstableApi::class)
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            if (isAndroidAuto(session, browser) && LibraryStore.hasPermission(context)) {
                scope.launch { LibraryStore.refresh(context) }
            }
            return Futures.immediateFuture(LibraryResult.ofItem(this.browser.root(), null))
        }

        /** 一覧の更新の知らせを受け取る（onSubscribe）ためにも必要。 */
        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            this@Callback.browser.item(mediaId)?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val items = this@Callback.browser.children(parentId)
                ?: return@future LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            val start = (page.toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt()
            LibraryResult.ofItemList(items.drop(start).take(pageSize), params)
        }

        /**
         * 車の画面で曲を選ぶと、その項目の ID だけの MediaItem が 1 つ届くので、スマホの画面で同じ曲を押したときと同じ
         * 再生キューに置き換える。音声などの「音楽をかけて」（検索語のない再生の操作）では、今のキューか前回のキューを使う。
         * 検索語のある再生の操作では、検索で見つかったものの再生キューにする。
         * 失敗にすると、Media3 は操作を無視する（再生中の曲は変わらない）。
         */
        @OptIn(UnstableApi::class)
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val request = mediaItems.singleOrNull()
            // どんな検索語が届いたかを調べられるよう、記録する
            request?.requestMetadata?.let { r ->
                if (r.searchQuery == null && r.mediaUri == null) return@let
                Log.i(TAG, "検索での再生の操作：「${r.searchQuery}」 ${r.mediaUri} ${describeExtras(r.extras)}（${controller.packageName}）")
            }
            return when {
                request != null && BrowseTree.isTrackId(request.mediaId) -> scope.future { select(request.mediaId) }
                request != null && request.searchQueries().isNotEmpty() -> scope.future { search(request.searchQueries()) }
                request != null && request.isPlayAnything() -> scope.future { previousQueue(mediaSession) }
                else -> super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
        }

        private fun MediaItem.isPlayAnything(): Boolean =
            mediaId.isEmpty() && requestMetadata.mediaUri == null && requestMetadata.searchQuery.isNullOrBlank()

        private fun MediaItem.searchQueries(): List<String> =
            if (mediaId.isEmpty()) voiceQueries(requestMetadata.searchQuery, requestMetadata.extras) else emptyList()

        @OptIn(UnstableApi::class)
        private suspend fun search(queries: List<String>): MediaSession.MediaItemsWithStartPosition =
            browser.queueFromSearch(queries) ?: run {
                Log.i(TAG, "検索語に合う曲がない")
                throw IllegalArgumentException("検索語に合う曲がない")
            }

        @OptIn(UnstableApi::class)
        private suspend fun select(id: String): MediaSession.MediaItemsWithStartPosition =
            browser.queueFrom(id) ?: throw IllegalArgumentException("選んだ曲が見つからない")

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
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future { previousQueue(mediaSession) }

        /** 今の再生キュー。空なら、前回の再生キューを今のライブラリの曲で作り直す。 */
        @OptIn(UnstableApi::class)
        private suspend fun previousQueue(mediaSession: MediaSession): MediaSession.MediaItemsWithStartPosition {
            mediaSession.player.currentItems()?.let { return it }
            val saved = QueueStore.load() ?: throw IllegalStateException("前回の再生キューがない")
            val restored = saved.toMediaItems(LibraryStore.refresh(context).tracksById)
            // ライブラリを読み込んでいる間に、画面がキューを戻したか、ユーザーが曲を選んだときは、そのキューを使う
            return mediaSession.player.currentItems()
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
         * MediaStore の ID でないもの（検索語だけの操作など）は再生できないので、失敗にして操作を無視する。
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val id = item.mediaId.toLongOrNull()
                    ?: return Futures.immediateFailedFuture(UnsupportedOperationException("再生できない項目"))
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

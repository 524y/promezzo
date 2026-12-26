package app.promezzo.playback

import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import app.promezzo.dsp.CurveHold
import app.promezzo.dsp.DspChain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.IdentityHashMap

/**
 * 再生を始めるとき（play）と、再生中にユーザーが曲を切り替えたとき・シークしたときに、その位置のゲイン曲線が
 * まだなければ（解析中なら）、音を出さずに待ってから再生する Player（判断は [PlayGate] と [DspChain.isReady]）。
 *
 * 曲の初めの部分の解析は短時間で終わる。解析が済んでいない先の位置へシークしたときは、解析がそこまで進むのを待つ。
 * 待つ時間が [CurveHold.LIMIT_MS] を超えたら、0 dB（元の音量）で再生する。
 * 自動で次の曲に進むときは、ここでは待たない（ギャップレス再生を保つ。曲線がなければ [ProcessingAudioSink] が待つ）。
 *
 * 待っている間は Player を止めているが、コントローラー（画面、通知、ロック画面）には playWhenReady を true と伝える
 * （[getPlayWhenReady] と、listener に届ける onPlayWhenReadyChanged）。ボタンが「一時停止」の表示になり、押すと
 * [pause] が呼ばれて待つのをやめる。MediaSession は onPlayWhenReadyChanged の引数の値を取り込むので、
 * getter だけでなくイベントも合わせる（[PlayWhenReadyFilter]）。
 *
 * 待っている間にイヤホンなどが外れたときと、ほかのアプリが再生を始めたときは、待つのをやめる。Player はすでに
 * 止まっているので、Player が自分で一時停止するのに任せると、待ち終わったときにスピーカーから鳴り始めてしまう。
 * どちらの知らせも音声フォーカスを取得していないと届かないので、待ち始めるときに取得する（[takeAudioFocus]）。
 *
 * コントローラーに伝えるアルバムアートも、ここで差し替える（[replaceArtwork]。[LevelBadge] が使う）。
 */
class CurveWaitingPlayer(
    player: Player,
    private val chain: DspChain,
    private val scope: CoroutineScope,
    private val waitLock: WaitLock,
    private val outputs: AudioOutputs,
) : ForwardingPlayer(player) {

    /**
     * 待っている間、端末がスリープして解析が止まらないようにする。
     * Player の wake lock は、待つために Player を止めている間は解放されるため、別に用意する。
     */
    interface WaitLock {
        fun acquire(timeoutMs: Long)
        fun release()
    }

    /** 音の出力先。 */
    fun interface AudioOutputs {
        /** イヤホンやスピーカーなど、本体のスピーカー以外の出力先がつながっているか。 */
        fun hasExternalOutput(): Boolean
    }

    /** 曲を解析できるか（できない曲は待たない）。[CurveCoordinator] を作った後に設定する。 */
    var canAnalyze: (MediaItem) -> Boolean = { false }

    private val gate = PlayGate()
    private var waitJob: Job? = null
    private val filters = IdentityHashMap<Player.Listener, PlayWhenReadyFilter>()

    init {
        updateHoldPaused()
        // 音声フォーカスを失ったときなど、このクラスの play と pause を通らない変化も反映する
        super.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // 待っている間は Player が止まっているので、値は false のまま、理由だけが変わって届く
                val interrupted = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                if (gate.waiting && !playWhenReady && interrupted) stopWaiting() else updateHoldPaused()
            }
        })
    }

    /** 再生する意図がない間は、曲線を待つ時間に数えない（[CurveHold.paused]）。 */
    private fun updateHoldPaused() {
        chain.hold.paused = !playWhenReady
    }

    /** コントローラーに伝えるアルバムアートの差し替え。[appliesTo] が true を返す metadata の曲で、[data] の画像を伝える。 */
    class ArtworkReplacement(val data: ByteArray, val appliesTo: (MediaMetadata) -> Boolean)

    private var artwork: ArtworkReplacement? = null

    /** 最後に差し替えた metadata と、差し替える前の metadata（metadata は何度も読まれるので、毎回作り直さない） */
    private var replacedMetadata: Pair<MediaMetadata, MediaMetadata>? = null

    /**
     * アルバムアートを差し替えて、コントローラーに知らせる。null なら元に戻す。
     * 対象でない曲に変わったときは、次に呼ばれるまで元の画像を伝える。
     */
    @OptIn(UnstableApi::class)
    fun replaceArtwork(replacement: ArtworkReplacement?) {
        val before = mediaMetadata
        artwork = replacement
        replacedMetadata = null
        val after = mediaMetadata
        if (before == after) return
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_MEDIA_METADATA_CHANGED).build())
        for (filter in filters.values.toList()) {
            filter.notifyMetadata(after)
            filter.onEvents(this, events)
        }
    }

    override fun getMediaMetadata(): MediaMetadata = withArtwork(super.getMediaMetadata())

    private fun withArtwork(metadata: MediaMetadata): MediaMetadata {
        val current = artwork ?: return metadata
        replacedMetadata?.let { (from, to) -> if (from === metadata) return to }
        if (!current.appliesTo(metadata)) return metadata
        val type = metadata.artworkDataType ?: MediaMetadata.PICTURE_TYPE_FRONT_COVER
        val replaced = metadata.buildUpon().setArtworkData(current.data, type).build()
        replacedMetadata = metadata to replaced
        return replaced
    }

    override fun getPlayWhenReady(): Boolean = gate.reportedPlayWhenReady(super.getPlayWhenReady())

    /** 待っているかどうかに関係なく、Player 自体の playWhenReady */
    private fun playerPlayWhenReady(): Boolean = super.getPlayWhenReady()

    override fun addListener(listener: Player.Listener) {
        if (filters.containsKey(listener)) return
        val filter = PlayWhenReadyFilter(listener, playWhenReady)
        filters[listener] = filter
        super.addListener(filter)
    }

    override fun removeListener(listener: Player.Listener) {
        filters.remove(listener)?.let { super.removeListener(it) }
    }

    /** 待つ状態が変わって、コントローラーに伝える playWhenReady が変わったら知らせる。 */
    private fun syncPlayWhenReady() {
        updateHoldPaused()
        for (filter in filters.values.toList()) filter.sync(fromEvent = false)
    }

    /**
     * listener に、[getPlayWhenReady] の値（待っている間は true）で onPlayWhenReadyChanged を届ける。
     * 値が前回届けたものと同じなら届けない（待つために Player を止めたときのイベントなど）。
     *
     * Player.Listener のメソッドはすべて Java の default メソッドで、Kotlin の委譲（by）では転送されないので、
     * すべて明示的に転送する（Media3 1.11.1 の Player.Listener の全メソッド）。
     */
    @OptIn(UnstableApi::class)
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private inner class PlayWhenReadyFilter(
        private val delegate: Player.Listener,
        private var reported: Boolean,
    ) : Player.Listener {

        fun sync(fromEvent: Boolean, reason: Int = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
            val value = this@CurveWaitingPlayer.playWhenReady
            if (value == reported) return
            reported = value
            delegate.onPlayWhenReadyChanged(value, reason)
            // Player のイベントでないときは onEvents も届ける（Player のイベントなら、Player が onEvents を届ける）
            if (!fromEvent) {
                val events = FlagSet.Builder().add(Player.EVENT_PLAY_WHEN_READY_CHANGED).build()
                delegate.onEvents(this@CurveWaitingPlayer, Player.Events(events))
            }
        }

        /** 差し替え済みの metadata を、そのまま届ける。 */
        fun notifyMetadata(metadata: MediaMetadata) = delegate.onMediaMetadataChanged(metadata)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = sync(fromEvent = true, reason)

        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) =
            delegate.onPlayerStateChanged(this@CurveWaitingPlayer.playWhenReady, playbackState)

        override fun onEvents(player: Player, events: Player.Events) = delegate.onEvents(player, events)
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = delegate.onTimelineChanged(timeline, reason)
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
            delegate.onMediaItemTransition(mediaItem, reason)
        override fun onTracksChanged(tracks: Tracks) = delegate.onTracksChanged(tracks)
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
            delegate.onMediaMetadataChanged(withArtwork(mediaMetadata))
        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) =
            delegate.onPlaylistMetadataChanged(mediaMetadata)
        override fun onIsLoadingChanged(isLoading: Boolean) = delegate.onIsLoadingChanged(isLoading)
        override fun onLoadingChanged(isLoading: Boolean) = delegate.onLoadingChanged(isLoading)
        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
            delegate.onAvailableCommandsChanged(availableCommands)
        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) =
            delegate.onTrackSelectionParametersChanged(parameters)
        override fun onPlaybackStateChanged(playbackState: Int) = delegate.onPlaybackStateChanged(playbackState)
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) =
            delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
        override fun onIsPlayingChanged(isPlaying: Boolean) = delegate.onIsPlayingChanged(isPlaying)
        override fun onRepeatModeChanged(repeatMode: Int) = delegate.onRepeatModeChanged(repeatMode)
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) =
            delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
        override fun onPlayerError(error: PlaybackException) = delegate.onPlayerError(error)
        override fun onPlayerErrorChanged(error: PlaybackException?) = delegate.onPlayerErrorChanged(error)
        override fun onPositionDiscontinuity(reason: Int) = delegate.onPositionDiscontinuity(reason)
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) = delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
            delegate.onPlaybackParametersChanged(playbackParameters)
        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) =
            delegate.onSeekBackIncrementChanged(seekBackIncrementMs)
        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) =
            delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)
        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) =
            delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
        override fun onAudioSessionIdChanged(audioSessionId: Int) = delegate.onAudioSessionIdChanged(audioSessionId)
        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) =
            delegate.onAudioAttributesChanged(audioAttributes)
        override fun onVolumeChanged(volume: Float) = delegate.onVolumeChanged(volume)
        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) =
            delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) = delegate.onDeviceInfoChanged(deviceInfo)
        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = delegate.onDeviceVolumeChanged(volume, muted)
        override fun onVideoSizeChanged(videoSize: VideoSize) = delegate.onVideoSizeChanged(videoSize)
        override fun onSurfaceSizeChanged(width: Int, height: Int) = delegate.onSurfaceSizeChanged(width, height)
        override fun onRenderedFirstFrame() = delegate.onRenderedFirstFrame()
        override fun onCues(cues: List<Cue>) = delegate.onCues(cues)
        override fun onCues(cueGroup: CueGroup) = delegate.onCues(cueGroup)
        override fun onMetadata(metadata: Metadata) = delegate.onMetadata(metadata)
    }

    /** 現在の位置のゲイン曲線があるか。待つ必要がない場合（解析できない曲など）も true。 */
    private fun curveReady(): Boolean {
        val item = currentMediaItem ?: return true
        return chain.isReady(item.mediaId, currentPosition * 1000) || !canAnalyze(item)
    }

    /**
     * ユーザーによる曲の切り替えとシーク。移った先の位置で再生を待つかを判断する。
     *
     * 待つ場合は切り替えた直後に再生を止める。Player への操作は再生スレッドに順に届き、
     * 移った先の音の処理は切り替えの後に予約されるので、その音が出る前に止まる。
     */
    private inline fun manualSwitch(switch: () -> Unit) {
        val wantsToPlay = gate.wantsToPlay(playerPlayWhenReady())
        cancelWait()
        chain.hold.retry()
        switch()
        perform(gate.afterManualSwitch(wantsToPlay, playerPlayWhenReady(), curveReady()))
    }

    private fun perform(action: PlayGate.Action) {
        when (action) {
            PlayGate.Action.NONE -> Unit
            PlayGate.Action.PLAY -> super.play()
            PlayGate.Action.PAUSE_AND_WAIT -> {
                super.pause()
                startWait()
            }
            PlayGate.Action.WAIT -> startWait()
        }
        syncPlayWhenReady()
    }

    private fun startWait() {
        cancelWait()
        waitLock.acquire(CurveHold.LIMIT_MS + WAIT_LOCK_MARGIN_MS)
        val hadExternalOutput = outputs.hasExternalOutput()
        waitJob = scope.launch {
            val ready = withTimeoutOrNull(CurveHold.LIMIT_MS) {
                while (!curveReady()) delay(POLL_MS)
                true
            }
            if (ready == null) currentMediaItem?.let { chain.hold.giveUp(it.mediaId) }
            // イヤホンなどが外れた知らせ（ACTION_AUDIO_BECOMING_NOISY）が届かなかった場合に備えて、鳴らす前に出力先を確かめる
            if (hadExternalOutput && !outputs.hasExternalOutput()) {
                stopWaiting()
            } else {
                perform(gate.onWaitEnded())
                // Player が再生を始めて自分の wake lock を取得した後で解放する
                waitLock.release()
            }
        }
    }

    /**
     * 音を出さずに、Player に音声フォーカスを取得させる。待っている間に起きたことの知らせを受け取るため。
     * ほかのアプリの再生は、待ち終わったときではなく、ユーザーが再生を押したこの時点で止まる。
     *
     * ExoPlayer が音声フォーカスを取得するのは play のときだけで、pause では手放さない。続けて呼べば、曲線がない位置の音は
     * [CurveHold] が止めているので、何も鳴らない。取得できなければ（通話中など）、ExoPlayer が AUDIO_FOCUS_LOSS を知らせるので、
     * 待つのをやめる。STATE_IDLE では取得しないので、prepare の後に呼ぶ。
     */
    private fun takeAudioFocus() {
        if (playerPlayWhenReady()) return
        super.play()
        super.pause()
    }

    /** 待つのをやめて、一時停止の状態にする（Player はすでに止まっている）。 */
    private fun stopWaiting() {
        cancelWait()
        gate.onPause()
        syncPlayWhenReady()
    }

    private fun cancelWait() {
        waitJob?.cancel()
        waitJob = null
        waitLock.release()
    }

    override fun play() {
        cancelWait()
        val action = gate.onPlay(curveReady())
        if (gate.waiting) takeAudioFocus()
        perform(action)
    }

    /** エラーで止まると音声フォーカスを手放すので、次の曲に進んで（[FailedTrackSkipper]）待っているときは取得し直す。 */
    override fun prepare() {
        super.prepare()
        if (gate.waiting) takeAudioFocus()
    }

    override fun pause() {
        cancelWait()
        gate.onPause()
        super.pause()
        syncPlayWhenReady()
    }

    override fun stop() {
        cancelWait()
        gate.onPause()
        super.stop()
        syncPlayWhenReady()
    }

    private companion object {
        const val POLL_MS = 50L
        const val WAIT_LOCK_MARGIN_MS = 1000L
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) {
        manualSwitch { super.setMediaItems(mediaItems) }
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        manualSwitch { super.setMediaItems(mediaItems, resetPosition) }
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        manualSwitch { super.setMediaItems(mediaItems, startIndex, startPositionMs) }
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        manualSwitch { super.setMediaItem(mediaItem) }
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        manualSwitch { super.setMediaItem(mediaItem, startPositionMs) }
    }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
        manualSwitch { super.setMediaItem(mediaItem, resetPosition) }
    }

    /** 再生中の曲を削除すると次の曲に移るので、曲の切り替えとして扱う。 */
    override fun removeMediaItem(index: Int) {
        if (index == currentMediaItemIndex) {
            manualSwitch { super.removeMediaItem(index) }
        } else {
            super.removeMediaItem(index)
        }
    }

    override fun seekToNext() {
        manualSwitch { super.seekToNext() }
    }

    override fun seekToNextMediaItem() {
        manualSwitch { super.seekToNextMediaItem() }
    }

    override fun seekToPrevious() {
        manualSwitch { super.seekToPrevious() }
    }

    override fun seekToPreviousMediaItem() {
        manualSwitch { super.seekToPreviousMediaItem() }
    }

    override fun seekTo(positionMs: Long) {
        manualSwitch { super.seekTo(positionMs) }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        manualSwitch { super.seekTo(mediaItemIndex, positionMs) }
    }

    override fun seekToDefaultPosition() {
        manualSwitch { super.seekToDefaultPosition() }
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        manualSwitch { super.seekToDefaultPosition(mediaItemIndex) }
    }

    override fun seekBack() {
        manualSwitch { super.seekBack() }
    }

    override fun seekForward() {
        manualSwitch { super.seekForward() }
    }
}

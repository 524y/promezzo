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
import app.promezzo.dsp.DspChain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.IdentityHashMap

/**
 * ユーザーが別の曲を選んだとき（曲の選択・スキップ・前の曲）に、AGC のゲインをリセットする Player。
 *
 * 自動で次の曲に移るとき（楽章が続く場合）はリセットせず、ゲインを引き継ぐ。
 * 曲が切り替わったことを知らせるイベントは、新しい曲の音の処理が始まった後に届くことがある。
 * そのため、イベントではなく操作を受け取った時点でリセットを要求する。
 *
 * また、再生を始めるとき（play）と、再生中にユーザーが曲を切り替えたときに、その曲のゲイン曲線がまだなければ
 * （解析中なら）、音を出さずに最大 [PLAY_WAIT_MS] だけ待ってから再生する（判断は [PlayGate]）。
 * 曲の初めの部分の解析は短時間で終わるので、初めからゲイン曲線で再生できる。
 * 上限時間を過ぎたらリアルタイム AGC で再生する。自動で次の曲に進むときは待たない（ギャップレス再生を保つ）。
 *
 * 待っている間は Player を止めているが、コントローラー（画面、通知、ロック画面）には playWhenReady を true と伝える
 * （[getPlayWhenReady] と、listener に届ける onPlayWhenReadyChanged）。ボタンが「一時停止」の表示になり、押すと
 * [pause] が呼ばれて待つのをやめる。MediaSession は onPlayWhenReadyChanged の引数の値を取り込むので、
 * getter だけでなくイベントも合わせる（[PlayWhenReadyFilter]）。
 */
class GainResettingPlayer(
    player: Player,
    private val chain: DspChain,
    private val scope: CoroutineScope,
) : ForwardingPlayer(player) {

    /** ゲイン曲線の準備ができているかを調べる。CurveCoordinator を作った後に設定する。 */
    var curveCoordinator: CurveCoordinator? = null

    private val gate = PlayGate()
    private var waitJob: Job? = null
    private val filters = IdentityHashMap<Player.Listener, PlayWhenReadyFilter>()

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
            val value = this@GainResettingPlayer.playWhenReady
            if (value == reported) return
            reported = value
            delegate.onPlayWhenReadyChanged(value, reason)
            // Player のイベントでないときは onEvents も届ける（Player のイベントなら、Player が onEvents を届ける）
            if (!fromEvent) {
                val events = FlagSet.Builder().add(Player.EVENT_PLAY_WHEN_READY_CHANGED).build()
                delegate.onEvents(this@GainResettingPlayer, Player.Events(events))
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = sync(fromEvent = true, reason)

        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) =
            delegate.onPlayerStateChanged(this@GainResettingPlayer.playWhenReady, playbackState)

        override fun onEvents(player: Player, events: Player.Events) = delegate.onEvents(player, events)
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = delegate.onTimelineChanged(timeline, reason)
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
            delegate.onMediaItemTransition(mediaItem, reason)
        override fun onTracksChanged(tracks: Tracks) = delegate.onTracksChanged(tracks)
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = delegate.onMediaMetadataChanged(mediaMetadata)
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

    /** 現在の曲のゲイン曲線があるか。解析できない曲（待っても曲線ができない）も true。 */
    private fun curveReady(): Boolean {
        val coordinator = curveCoordinator ?: return true
        val item = currentMediaItem ?: return true
        return coordinator.hasCurve(item.mediaId) || !coordinator.canAnalyze(item)
    }

    /**
     * ユーザーによる曲の切り替え。ゲインのリセットを要求し、切り替えた先の曲で再生を待つかを判断する。
     *
     * 待つ場合は切り替えた直後に再生を止める。Player への操作は再生スレッドに順に届き、
     * 新しい曲の音の処理は切り替えの後に予約されるので、新しい曲の音が出る前に止まる。
     */
    private inline fun manualSwitch(switch: () -> Unit) {
        val wantsToPlay = gate.wantsToPlay(playerPlayWhenReady())
        waitJob?.cancel()
        chain.requestGainReset()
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
        waitJob?.cancel()
        val coordinator = curveCoordinator
        val id = currentMediaItem?.mediaId
        waitJob = scope.launch {
            if (coordinator != null && id != null) {
                withTimeoutOrNull(PLAY_WAIT_MS) {
                    while (!coordinator.hasCurve(id)) delay(POLL_MS)
                }
            }
            perform(gate.onWaitEnded())
        }
    }

    override fun play() {
        waitJob?.cancel()
        perform(gate.onPlay(curveReady()))
    }

    override fun pause() {
        waitJob?.cancel()
        gate.onPause()
        super.pause()
        syncPlayWhenReady()
    }

    override fun stop() {
        waitJob?.cancel()
        gate.onPause()
        super.stop()
        syncPlayWhenReady()
    }

    private companion object {
        const val PLAY_WAIT_MS = 2000L
        const val POLL_MS = 50L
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

    override fun seekToNext() {
        manualSwitch { super.seekToNext() }
    }

    override fun seekToNextMediaItem() {
        manualSwitch { super.seekToNextMediaItem() }
    }

    /** 再生位置によっては同じ曲の先頭に戻るが、その場合も聴き直しとしてリセットする。 */
    override fun seekToPrevious() {
        manualSwitch { super.seekToPrevious() }
    }

    override fun seekToPreviousMediaItem() {
        manualSwitch { super.seekToPreviousMediaItem() }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (mediaItemIndex != currentMediaItemIndex) {
            manualSwitch { super.seekTo(mediaItemIndex, positionMs) }
        } else {
            super.seekTo(mediaItemIndex, positionMs)
        }
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (mediaItemIndex != currentMediaItemIndex) {
            manualSwitch { super.seekToDefaultPosition(mediaItemIndex) }
        } else {
            super.seekToDefaultPosition(mediaItemIndex)
        }
    }
}

package app.promezzo.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.promezzo.dsp.DspChain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
        val wantsToPlay = gate.wantsToPlay(playWhenReady)
        waitJob?.cancel()
        chain.requestGainReset()
        switch()
        perform(gate.afterManualSwitch(wantsToPlay, playWhenReady, curveReady()))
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
    }

    override fun stop() {
        waitJob?.cancel()
        gate.onPause()
        super.stop()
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

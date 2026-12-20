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
 * また、再生を始めるときに、その曲のゲイン曲線がまだなければ（解析中なら）、最大 [PLAY_WAIT_MS] だけ
 * 待ってから再生する。曲の初めの部分の解析は短時間で終わるので、初めからゲイン曲線で再生できる。
 */
class GainResettingPlayer(
    player: Player,
    private val chain: DspChain,
    private val scope: CoroutineScope,
) : ForwardingPlayer(player) {

    /** ゲイン曲線の準備ができているかを調べる。CurveCoordinator を作った後に設定する。 */
    var curveCoordinator: CurveCoordinator? = null

    private var pendingPlay: Job? = null

    private fun reset() {
        pendingPlay?.cancel()
        chain.requestGainReset()
    }

    override fun play() {
        pendingPlay?.cancel()
        val coordinator = curveCoordinator
        val id = currentMediaItem?.mediaId
        if (coordinator == null || id == null || coordinator.hasCurve(id) || !coordinator.canAnalyze(id)) {
            super.play()
            return
        }
        pendingPlay = scope.launch {
            withTimeoutOrNull(PLAY_WAIT_MS) {
                while (!coordinator.hasCurve(id)) delay(POLL_MS)
            }
            super.play()
        }
    }

    override fun pause() {
        pendingPlay?.cancel()
        super.pause()
    }

    override fun stop() {
        pendingPlay?.cancel()
        super.stop()
    }

    private companion object {
        const val PLAY_WAIT_MS = 2000L
        const val POLL_MS = 50L
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) {
        reset(); super.setMediaItems(mediaItems)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        reset(); super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        reset(); super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        reset(); super.setMediaItem(mediaItem)
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        reset(); super.setMediaItem(mediaItem, startPositionMs)
    }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
        reset(); super.setMediaItem(mediaItem, resetPosition)
    }

    override fun seekToNext() {
        reset(); super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        reset(); super.seekToNextMediaItem()
    }

    /** 再生位置によっては同じ曲の先頭に戻るが、その場合も聴き直しとしてリセットする。 */
    override fun seekToPrevious() {
        reset(); super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        reset(); super.seekToPreviousMediaItem()
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (mediaItemIndex != currentMediaItemIndex) reset()
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (mediaItemIndex != currentMediaItemIndex) reset()
        super.seekToDefaultPosition(mediaItemIndex)
    }
}

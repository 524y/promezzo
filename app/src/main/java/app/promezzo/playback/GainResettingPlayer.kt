package app.promezzo.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.promezzo.dsp.DspChain

/**
 * ユーザーが別の曲を選んだとき（曲の選択・スキップ・前の曲）に、AGC のゲインをリセットする Player。
 *
 * 自動で次の曲に移るとき（楽章が続く場合）はリセットせず、ゲインを引き継ぐ。
 * 曲が切り替わったことを知らせるイベントは、新しい曲の音の処理が始まった後に届くことがある。
 * そのため、イベントではなく操作を受け取った時点でリセットを要求する。
 */
class GainResettingPlayer(player: Player, private val chain: DspChain) : ForwardingPlayer(player) {

    private fun reset() = chain.requestGainReset()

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

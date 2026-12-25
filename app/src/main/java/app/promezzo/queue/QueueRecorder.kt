package app.promezzo.queue

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.promezzo.playback.EXTRA_WORK_ID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 再生キューと再生位置を [QueueStore] に記録する。再生サービスのメインスレッドで動かす。
 *
 * - 再生中は 5 秒ごと、一時停止したとき、曲が変わったとき、位置を移動したとき、キューを変えたときに記録する。
 * - キューが空になったら記録を削除する。
 * - キューの最後まで再生したら記録を削除する（次回の起動時には戻さない）。
 *   キューが空のまま再生の操作を受けたときも STATE_ENDED になるが、前回の記録を戻す前なので削除しない。
 */
class QueueRecorder(private val player: Player, private val scope: CoroutineScope) : Player.Listener {

    private var job: Job? = null

    fun start() {
        player.addListener(this)
        job = scope.launch {
            while (isActive) {
                delay(5_000)
                if (player.isPlaying) save()
            }
        }
    }

    fun stop() {
        save()
        player.removeListener(this)
        job?.cancel()
        job = null
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = save()

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
        if (timeline.isEmpty) QueueStore.clear() else save()
    }

    /** 一時停止中や、ゲイン曲線を待っている間に移動した位置は、ほかの時点では記録されない。 */
    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) save()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) save()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) QueueStore.clear()
    }

    private fun save() {
        if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) return
        if (player.currentMediaItem == null) return
        val items = (0 until player.mediaItemCount).map { i ->
            player.getMediaItemAt(i).let { SavedItem(it.mediaId, it.mediaMetadata.extras?.getString(EXTRA_WORK_ID)) }
        }
        QueueStore.save(SavedQueue(items, player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0)))
    }
}

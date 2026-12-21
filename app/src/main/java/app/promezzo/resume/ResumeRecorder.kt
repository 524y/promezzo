package app.promezzo.resume

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.promezzo.playback.EXTRA_WORK_ID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 再生中の作品の位置を [ResumeStore] に、再生キューと位置を [QueueStore] に記録する。再生サービスのメインスレッドで動かす。
 *
 * - 再生中は 5 秒ごと、一時停止したとき、曲が変わったとき（キューを変えたときも）に記録する。
 * - 作品の最後まで聴き終えたら（自動で次の作品に進んだ、またはキューの最後まで再生した）作品の記録を削除する。
 * - キューの最後まで再生したら、キューの記録も削除する（次回の起動時には戻さない）。
 */
class ResumeRecorder(private val player: Player, private val scope: CoroutineScope) : Player.Listener {

    private var job: Job? = null
    private var currentWorkId: String? = null

    fun start() {
        currentWorkId = player.currentMediaItem?.workId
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

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val previous = currentWorkId
        val next = mediaItem?.workId
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && previous != null && previous != next) {
            ResumeStore.remove(previous)
        }
        currentWorkId = next
        save()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) save()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) {
            player.currentMediaItem?.workId?.let(ResumeStore::remove)
            QueueStore.clear()
        }
    }

    private fun save() {
        if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) return
        val item = player.currentMediaItem ?: return
        saveQueue()
        val workId = item.workId ?: return
        val index = player.currentMediaItemIndex
        val firstIndex = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).workId == workId } ?: index
        val position = player.currentPosition.coerceAtLeast(0)
        if (!ResumeRules.shouldRecord(index == firstIndex, position)) return
        ResumeStore.save(workId, ResumePoint(item.mediaId, position, System.currentTimeMillis()))
    }

    private fun saveQueue() {
        val items = (0 until player.mediaItemCount).map { i ->
            player.getMediaItemAt(i).let { SavedItem(it.mediaId, it.workId) }
        }
        QueueStore.save(SavedQueue(items, player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0)))
    }

    private val MediaItem.workId: String? get() = mediaMetadata.extras?.getString(EXTRA_WORK_ID)
}

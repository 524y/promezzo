package app.promezzo.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import app.promezzo.library.Album
import app.promezzo.library.Catalog
import app.promezzo.library.Performance
import app.promezzo.library.Track
import app.promezzo.queue.SavedQueue

/** @param workId 作品の ID（ゲイン曲線を作品の境目で区切るのに使う。[app.promezzo.library.Performance.id]） */
fun Track.toMediaItem(workId: String? = null): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri.toUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setComposer(composer)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setDiscNumber(discNumber)
                .setTrackNumber(trackNumber)
                .setExtras(
                    Bundle().apply {
                        putString(EXTRA_CACHE_KEY, cacheKey)
                        putLong(EXTRA_ALBUM_ID, albumId)
                        workId?.let { putString(EXTRA_WORK_ID, it) }
                    },
                )
                .build(),
        )
        .build()

/** アルバム全体の再生キュー。ゲイン曲線は作品の境目で区切る。 */
fun Album.toMediaItems(catalog: Catalog?): List<MediaItem> {
    val workIds = catalog?.workIds(this)
    return tracks.mapIndexed { i, t -> t.toMediaItem(workIds?.get(i)) }
}

/** 作品の 1 つの演奏（の楽章）だけの再生キュー。 */
fun Performance.toMediaItems(): List<MediaItem> = tracks.map { it.toMediaItem(id) }

/**
 * 保存した再生キューを、今のライブラリの曲（[tracksById]）で作り直す。
 * 削除された曲は除き、残る曲がなければ null。
 */
@OptIn(UnstableApi::class)
fun SavedQueue.toMediaItems(tracksById: Map<String, Track>): MediaItemsWithStartPosition? {
    val saved = restore(tracksById.keys) ?: return null
    val items = saved.items.map { tracksById.getValue(it.mediaId).toMediaItem(it.workId) }
    return MediaItemsWithStartPosition(items, saved.index, saved.positionMs)
}

/** MediaMetadata の extras に入れる、解析結果のキャッシュの照合用のキー */
const val EXTRA_CACHE_KEY = "app.promezzo.CACHE_KEY"

/** MediaMetadata の extras に入れる、MediaStore のアルバムの ID */
const val EXTRA_ALBUM_ID = "app.promezzo.ALBUM_ID"

/** MediaItem の extras に入れる、作品の ID */
const val EXTRA_WORK_ID = "app.promezzo.WORK_ID"

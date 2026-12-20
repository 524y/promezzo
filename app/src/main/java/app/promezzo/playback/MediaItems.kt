package app.promezzo.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.promezzo.library.Track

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
                        workId?.let { putString(EXTRA_WORK_ID, it) }
                    },
                )
                .build(),
        )
        .build()

/** MediaMetadata の extras に入れる、解析結果のキャッシュの照合用のキー */
const val EXTRA_CACHE_KEY = "app.promezzo.CACHE_KEY"

/** MediaItem の extras に入れる、作品の ID */
const val EXTRA_WORK_ID = "app.promezzo.WORK_ID"

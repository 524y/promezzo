package app.promezzo.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.promezzo.library.Track

fun Track.toMediaItem(): MediaItem =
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
                .setExtras(Bundle().apply { putString(EXTRA_CACHE_KEY, cacheKey) })
                .build(),
        )
        .build()

/** MediaMetadata の extras に入れる、解析結果のキャッシュの照合用のキー */
const val EXTRA_CACHE_KEY = "app.promezzo.CACHE_KEY"

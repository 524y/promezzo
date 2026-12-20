package app.promezzo.playback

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
                .build(),
        )
        .build()

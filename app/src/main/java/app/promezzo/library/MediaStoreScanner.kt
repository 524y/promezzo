package app.promezzo.library

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** MediaStore から端末内の音楽ファイルを読み込む。READ_MEDIA_AUDIO 権限が必要。 */
class MediaStoreScanner(private val context: Context) {

    suspend fun scan(): List<Track> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        // サンプリング周波数と量子化ビット数の列は Android 14（API 34）で追加された
        val hasFormatColumns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val formatColumns = if (hasFormatColumns) {
            arrayOf(MediaStore.Audio.Media.SAMPLERATE, MediaStore.Audio.Media.BITS_PER_SAMPLE)
        } else {
            emptyArray()
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.COMPOSER,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.DISC_NUMBER,
            MediaStore.Audio.Media.CD_TRACK_NUMBER,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            *formatColumns,
        )
        // 通知音・着信音・アラーム音は除く（フォルダによっては IS_MUSIC も付いている）
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND " +
            "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND ${MediaStore.Audio.Media.IS_ALARM} = 0"
        val tracks = mutableListOf<Track>()
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val composerCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.COMPOSER)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val albumArtistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
            val discCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISC_NUMBER)
            val cdTrackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.CD_TRACK_NUMBER)
            val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val bitrateCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE)
            val pathCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val modifiedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val sampleRateCol = if (hasFormatColumns) c.getColumnIndex(MediaStore.Audio.Media.SAMPLERATE) else -1
            val bitsCol = if (hasFormatColumns) c.getColumnIndex(MediaStore.Audio.Media.BITS_PER_SAMPLE) else -1

            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val (legacyDisc, legacyTrack) = LibraryGrouping.splitLegacyTrack(c.getInt(trackCol))
                tracks += Track(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    title = c.getString(titleCol) ?: "",
                    artist = c.getString(artistCol).nullIfUnknown(),
                    composer = c.getString(composerCol).nullIfUnknown(),
                    album = c.getString(albumCol) ?: "",
                    albumId = c.getLong(albumIdCol),
                    albumArtist = c.getString(albumArtistCol).nullIfUnknown(),
                    discNumber = LibraryGrouping.parseLeadingInt(c.getString(discCol)) ?: legacyDisc,
                    trackNumber = LibraryGrouping.parseLeadingInt(c.getString(cdTrackCol)) ?: legacyTrack,
                    durationMs = c.getLong(durationCol),
                    mimeType = c.getString(mimeCol),
                    bitrate = if (c.isNull(bitrateCol)) null else c.getInt(bitrateCol),
                    relativePath = c.getString(pathCol),
                    sampleRate = c.positiveIntOrNull(sampleRateCol),
                    bitsPerSample = c.positiveIntOrNull(bitsCol),
                    dateModified = c.getLong(modifiedCol),
                    size = c.getLong(sizeCol),
                )
            }
        }
        tracks.filter { LibraryGrouping.isMusic(it) }
    }

    private fun Cursor.positiveIntOrNull(column: Int): Int? =
        if (column < 0 || isNull(column)) null else getInt(column).takeIf { it > 0 }

    private fun String?.nullIfUnknown(): String? =
        if (this.isNullOrBlank() || this == MediaStore.UNKNOWN_STRING) null else this
}

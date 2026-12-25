package app.promezzo.library

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.core.net.toUri
import java.io.IOException

/** MediaStore からアルバムアートを読む。画面と、車の画面に画像を渡す ContentProvider の両方で使う。 */
object AlbumArtLoader {

    /**
     * アルバムのアートを [px] 以内の大きさで読む。ない場合は、曲のファイル（[trackUri]）に埋め込まれた画像を読む。
     * どちらもなければ null。ファイルを読むので、メインスレッド以外で呼ぶ。
     */
    fun load(context: Context, albumId: Long, trackUri: String, px: Int): Bitmap? {
        val size = Size(px, px)
        val albumUri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId)
        return tryLoad(context, albumUri, size) ?: tryLoad(context, trackUri.toUri(), size)
    }

    private fun tryLoad(context: Context, uri: Uri, size: Size): Bitmap? = try {
        context.contentResolver.loadThumbnail(uri, size, null)
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }
}

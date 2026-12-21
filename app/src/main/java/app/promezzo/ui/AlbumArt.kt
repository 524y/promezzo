package app.promezzo.ui

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** 読み込んだアルバムアート（アートがないアルバムは null を記録し、何度も読みに行かない） */
private object AlbumArtCache {
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing = HashSet<String>()

    fun get(key: String): Bitmap? = cache.get(key)

    @Synchronized
    fun isMissing(key: String) = key in missing

    @Synchronized
    fun put(key: String, bitmap: Bitmap?) {
        if (bitmap == null) missing += key else cache.put(key, bitmap)
    }
}

/**
 * MediaStore からアルバムアートを読む。アルバムのアートがない場合は、曲のファイルに埋め込まれた画像を読む。
 */
private suspend fun loadAlbumArt(context: Context, albumId: Long, trackUri: String, px: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        val size = Size(px, px)
        val albumUri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId)
        tryLoad(context, albumUri, size) ?: tryLoad(context, trackUri.toUri(), size)
    }

private fun tryLoad(context: Context, uri: Uri, size: Size): Bitmap? = try {
    context.contentResolver.loadThumbnail(uri, size, null)
} catch (e: IOException) {
    null
} catch (e: SecurityException) {
    null
}

/** アルバムアート。読み込み中やアートがないときは、四角い背景だけを表示する。 */
@Composable
fun AlbumArt(albumId: Long, trackUri: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    // 小さい表示でも大きい表示でも同じ画像を使えるよう、読み込むサイズを 2 段階にそろえる
    val loadPx = if (px <= 192) 192 else 512
    val key = "$albumId:$loadPx"
    // produceState の状態は key が変わっても前の値のまま残るので、key ごとに状態を作り直す
    // （残っていると、再生バーで曲を変えても前のアルバムの画像が表示され続ける）
    var bitmap by remember(key) { mutableStateOf(AlbumArtCache.get(key)) }
    LaunchedEffect(key) {
        if (bitmap == null && !AlbumArtCache.isMissing(key)) {
            val loaded = loadAlbumArt(context, albumId, trackUri, loadPx)
            AlbumArtCache.put(key, loaded)
            bitmap = loaded
        }
    }
    val shape = RoundedCornerShape(size / 12)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

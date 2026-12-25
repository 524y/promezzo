package app.promezzo.ui

import android.graphics.Bitmap
import android.util.LruCache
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
import app.promezzo.library.AlbumArtLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
            val loaded = withContext(Dispatchers.IO) { AlbumArtLoader.load(context, albumId, trackUri, loadPx) }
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

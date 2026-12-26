package app.promezzo.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.annotation.OptIn
import androidx.car.app.connection.CarConnection
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Observer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 車に接続している間、再生中の曲のアルバムアートに、処理の強さ（OFF・弱・強）の印を合成する。
 *
 * 車の画面の地図の横に出る小さい再生パネルには、アプリがボタンやアイコンを追加できないため。アルバムアートは MediaSession で
 * すべてのコントローラーに共通なので、車に接続している間は、スマホの通知とロック画面のアートにも印が付く。
 * アルバムアートが埋め込まれていない曲では何もしない。
 */
class LevelBadge(
    private val context: Context,
    private val player: Player,
    private val sessionPlayer: CurveWaitingPlayer,
    private val scope: CoroutineScope,
) {

    /** 再生中の曲に埋め込まれているアルバムアート */
    private val artwork = MutableStateFlow<ByteArray?>(null)
    private val connected = MutableStateFlow(false)
    private val connection = CarConnection(context).type
    private val connectionObserver = Observer<Int> {
        Log.i(TAG, "車との接続：$it")
        connected.value = it != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
    }
    private var job: Job? = null

    private val listener = object : Player.Listener {
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            artwork.value = mediaMetadata.artworkData
        }
    }

    fun start() {
        connection.observeForever(connectionObserver)
        player.addListener(listener)
        artwork.value = player.mediaMetadata.artworkData
        val level = DspController.settings.map { it.level }.distinctUntilChanged()
        job = scope.launch {
            combine(connected, level, artwork, ::Triple).collectLatest { (connected, level, original) ->
                when {
                    !connected -> sessionPlayer.replaceArtwork(null, null)
                    // 曲が変わった直後は、ファイルを読むまでアートがない。同じ画像の曲で印が消えないよう、前の差し替えを残す
                    original != null -> {
                        val badged = badged(original, level)
                        sessionPlayer.replaceArtwork(original, badged)
                        Log.i(TAG, "強さ $level の印：元の画像 ${original.size} バイト、合成後 ${badged?.size} バイト")
                    }
                    else -> Log.i(TAG, "アルバムアートが埋め込まれていない、または読み込み中")
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        player.removeListener(listener)
        connection.removeObserver(connectionObserver)
    }

    /** 画像 [original] に [level] の印を合成した JPEG。画像を読めなければ null。 */
    @OptIn(UnstableApi::class)
    private suspend fun badged(original: ByteArray, level: Int): ByteArray? = try {
        val loader = DataSourceBitmapLoader.Builder(context).setMaximumOutputDimension(SIZE_PX).build()
        val bitmap = loader.decodeBitmap(original).await()
        withContext(Dispatchers.Default) {
            ByteArrayOutputStream().also { draw(bitmap, level).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "アルバムアートを読めない", e)
        null
    }

    private fun draw(source: Bitmap, level: Int): Bitmap {
        val scale = (SIZE_PX.toFloat() / maxOf(source.width, source.height)).coerceAtMost(1f)
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        val result = createBitmap(width, height)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
        // 正方形でない画像は中央を正方形に切り抜いて表示されることがあるので、その範囲の左上に置く
        val side = minOf(width, height)
        val size = side * BADGE_SIZE
        val left = (width - side) / 2f + side * BADGE_MARGIN
        val top = (height - side) / 2f + side * BADGE_MARGIN
        paint.color = BADGE_COLOR
        val radius = size * ICON_RADIUS / ICON_FRAME
        canvas.drawRoundRect(left, top, left + size, top + size, radius, radius, paint)
        // アイコンの枠が印の端に重なるように、枠の外側の余白の分だけ広げて描く
        val outset = size * ICON_PADDING / ICON_FRAME
        context.getDrawable(LevelButton.iconOf(level))?.run {
            setBounds(
                (left - outset).roundToInt(),
                (top - outset).roundToInt(),
                (left + size + outset).roundToInt(),
                (top + size + outset).roundToInt(),
            )
            draw(canvas)
        }
        return result
    }

    private companion object {
        const val TAG = "LevelBadge"

        /** 合成した画像の長辺の最大の長さ */
        const val SIZE_PX = 800

        /** 印の大きさと端からの間隔（画像の短辺に対する割合）。小さい再生パネルでも読める大きさにする */
        const val BADGE_SIZE = 0.36f
        const val BADGE_MARGIN = 0.05f

        /** ic_level_* の枠の大きさ、枠の外側の余白、枠の角の半径（viewport の 24 に対する値） */
        const val ICON_FRAME = 20f
        const val ICON_PADDING = 2f
        const val ICON_RADIUS = 3f

        /** 印の背景（明るい画像の上でも、白い字が読めるように暗くする） */
        const val BADGE_COLOR = 0xD9000000.toInt()
    }
}

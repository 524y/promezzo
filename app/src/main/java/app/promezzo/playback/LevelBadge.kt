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
import app.promezzo.library.AlbumArtLoader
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
 *
 * 曲に画像が埋め込まれていないときは、アプリの画面と同じ画像（[AlbumArtLoader]。同じフォルダーの画像など）に合成する。
 */
class LevelBadge(
    private val context: Context,
    private val player: Player,
    private val sessionPlayer: CurveWaitingPlayer,
    private val scope: CoroutineScope,
) {

    /** 再生中の曲のアルバムアートの元 */
    private sealed interface Source {
        /** 曲に埋め込まれた画像 */
        class Embedded(val data: ByteArray) : Source

        /** 端末のアルバムの画像 */
        data class Stored(val albumId: Long, val trackUri: String) : Source
    }

    /** null は、曲がないか、曲のファイルを読む前で、画像が埋め込まれているかがまだわからない */
    private val source = MutableStateFlow<Source?>(null)
    private val connected = MutableStateFlow(false)
    private val connection = CarConnection(context).type
    private val connectionObserver = Observer<Int> {
        Log.i(TAG, "車との接続：$it")
        connected.value = it != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
    }
    private var job: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TRACKS_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
            ) {
                updateSource()
            }
        }
    }

    fun start() {
        connection.observeForever(connectionObserver)
        player.addListener(listener)
        updateSource()
        val level = DspController.settings.map { it.level }.distinctUntilChanged()
        job = scope.launch {
            combine(connected, level, source, ::Triple).collectLatest { (connected, level, source) ->
                when {
                    !connected -> sessionPlayer.replaceArtwork(null)
                    // 曲が変わった直後は、ファイルを読むまでわからない。同じ画像の曲で印が消えないよう、前の差し替えを残す
                    source != null -> {
                        val badged = badged(source, level)
                        sessionPlayer.replaceArtwork(
                            badged?.let { data -> CurveWaitingPlayer.ArtworkReplacement(data) { source.isArtworkOf(it) } },
                        )
                        val kind = if (source is Source.Embedded) "埋め込み" else "アルバムの画像"
                        Log.i(TAG, "強さ $level の印：$kind、合成後 ${badged?.size} バイト")
                    }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        player.removeListener(listener)
        connection.removeObserver(connectionObserver)
    }

    private fun updateSource() {
        val metadata = player.mediaMetadata
        val embedded = metadata.artworkData
        // STATE_IDLE ではファイルを読まないので、埋め込みの画像を待たない
        val loading = player.currentTracks.isEmpty && player.playbackState != Player.STATE_IDLE
        source.value = when {
            embedded != null -> (source.value as? Source.Embedded)?.takeIf { it.data === embedded } ?: Source.Embedded(embedded)
            loading -> null
            else -> metadata.albumId?.let { albumId ->
                player.currentMediaItem?.localConfiguration?.uri?.let { Source.Stored(albumId, it.toString()) }
            }
        }
    }

    /** [metadata] の曲のアルバムアートが、この画像か。 */
    private fun Source.isArtworkOf(metadata: MediaMetadata): Boolean = when (this) {
        is Source.Embedded -> data.contentEquals(metadata.artworkData)
        is Source.Stored -> metadata.artworkData == null && metadata.albumId == albumId
    }

    private val MediaMetadata.albumId: Long?
        get() = extras?.takeIf { it.containsKey(EXTRA_ALBUM_ID) }?.getLong(EXTRA_ALBUM_ID)

    /** 画像 [source] に [level] の印を合成した JPEG。画像がないか、読めなければ null。 */
    @OptIn(UnstableApi::class)
    private suspend fun badged(source: Source, level: Int): ByteArray? = try {
        val bitmap = when (source) {
            is Source.Embedded ->
                DataSourceBitmapLoader.Builder(context).setMaximumOutputDimension(SIZE_PX).build().decodeBitmap(source.data).await()
            is Source.Stored ->
                withContext(Dispatchers.IO) { AlbumArtLoader.load(context, source.albumId, source.trackUri, SIZE_PX) }
        }
        bitmap?.let {
            withContext(Dispatchers.Default) {
                ByteArrayOutputStream().also { out -> draw(it, level).compress(Bitmap.CompressFormat.JPEG, 90, out) }.toByteArray()
            }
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

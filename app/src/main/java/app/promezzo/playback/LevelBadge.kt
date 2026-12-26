package app.promezzo.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import androidx.annotation.OptIn
import androidx.car.app.connection.CarConnection
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.lifecycle.Observer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import app.promezzo.R
import app.promezzo.dsp.Preset
import app.promezzo.dsp.ProcessingLevel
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
 * 車に接続している間、再生中の曲のアルバムアートに、処理の強さ（OFF・Low・High）の印を合成する。
 *
 * 車の画面の地図の横に出る小さい再生パネルには、アプリがボタンやアイコンを追加できないため。アルバムアートは MediaSession で
 * すべてのコントローラーに共通なので、車に接続している間は、スマホの通知とロック画面のアートにも印が付く。
 *
 * 曲に画像が埋め込まれていないときは、アプリの画面と同じ画像（[AlbumArtLoader]。同じフォルダーの画像など）に合成する。
 * それもないときは、音符を描いた画像を作って合成する。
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
                        val art = load(source)
                        val badged = withContext(Dispatchers.Default) {
                            val bitmap = draw(art ?: placeholder(), level)
                            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
                        }
                        sessionPlayer.replaceArtwork(CurveWaitingPlayer.ArtworkReplacement(badged) { source.isArtworkOf(it) })
                        val kind = when {
                            art == null -> "代わりの画像"
                            source is Source.Embedded -> "埋め込み"
                            else -> "アルバムの画像"
                        }
                        Log.i(TAG, "強さ $level の印：$kind、合成後 ${badged.size} バイト")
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

    /** [source] の画像。画像がないか、読めなければ null。 */
    @OptIn(UnstableApi::class)
    private suspend fun load(source: Source): Bitmap? = try {
        when (source) {
            is Source.Embedded ->
                DataSourceBitmapLoader.Builder(context).setMaximumOutputDimension(SIZE_PX).build().decodeBitmap(source.data).await()
            is Source.Stored ->
                withContext(Dispatchers.IO) { AlbumArtLoader.load(context, source.albumId, source.trackUri, SIZE_PX) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "アルバムアートを読めない", e)
        null
    }

    /** アルバムアートがない曲の画像。Android Auto が画像のない曲に出すものに似せる。 */
    private fun placeholder(): Bitmap {
        val bitmap = createBitmap(SIZE_PX, SIZE_PX)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PLACEHOLDER_COLOR)
        context.getDrawable(R.drawable.ic_no_artwork)?.run {
            val margin = ((1 - PLACEHOLDER_NOTE_SIZE) / 2 * SIZE_PX).roundToInt()
            setBounds(margin, margin, SIZE_PX - margin, SIZE_PX - margin)
            draw(canvas)
        }
        return bitmap
    }

    private fun draw(source: Bitmap, level: Int): Bitmap {
        val scale = (SIZE_PX.toFloat() / maxOf(source.width, source.height)).coerceAtMost(1f)
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        val result = createBitmap(width, height)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
        // 正方形でない画像は中央を正方形に切り抜いて表示されることがあるので、その範囲の右下に置く
        val side = minOf(width, height).toFloat()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side, side)
        drawBadge(canvas, level)
        return result
    }

    /** 印を描く。座標は、画像の中央の正方形の一辺を 1 とした割合（左上が原点）。 */
    private fun drawBadge(canvas: Canvas, level: Int) {
        val bottom = ICON_CENTER + CIRCLE_RADIUS
        val top = bottom - BAR_HEIGHT
        val left = if (ProcessingLevel.presetOf(level) == Preset.HIGH) BAR_LEFT_HIGH else BAR_LEFT
        val shape = Path().apply {
            addCircle(ICON_CENTER, ICON_CENTER, CIRCLE_RADIUS, Path.Direction.CW)
            // 右端は丸の中心まで伸ばして、丸の下辺につなげる
            val corners = floatArrayOf(BAR_CORNER, BAR_CORNER, 0f, 0f, 0f, 0f, BAR_CORNER, BAR_CORNER)
            val bar = Path().apply { addRoundRect(left, top, ICON_CENTER, bottom, corners, Path.Direction.CW) }
            op(bar, Path.Op.UNION)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // 線の内側の半分は、後から塗る色で隠れる
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = OUTLINE * 2
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Color.WHITE
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.FILL
        paint.color = BADGE_COLOR
        canvas.drawPath(shape, paint)

        drawMark(canvas)
        drawLabel(canvas, ProcessingLevel.label(level), left, (top + bottom) / 2)
    }

    /** 帯の左端 [left] から丸までの間の中央に、[label] を描く。大文字の高さの中央を [centerY] に合わせる。 */
    private fun drawLabel(canvas: Canvas, label: String, left: Float, centerY: Float) {
        // 1 未満の大きさの字は正しく描けないので、画素の単位に近い大きさで描いて縮める
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = TEXT_SIZE * SIZE_PX
        }
        val right = ICON_CENTER - CIRCLE_RADIUS
        // 端末の書体によっては幅が広いので、帯に収まる大きさにする
        val maxWidth = (right - left - TEXT_MARGIN * 2) * SIZE_PX
        paint.textSize *= (maxWidth / paint.measureText(label)).coerceAtMost(1f)
        val capital = Rect().also { paint.getTextBounds("H", 0, 1, it) }
        canvas.withSave {
            scale(1f / SIZE_PX, 1f / SIZE_PX)
            drawText(label, (left + right) / 2 * SIZE_PX, centerY * SIZE_PX - capital.exactCenterY(), paint)
        }
    }

    /** 丸の中に promezzo のマークを描く。 */
    private fun drawMark(canvas: Canvas) {
        val drawable = context.getDrawable(R.drawable.ic_attribution) ?: return
        canvas.withSave {
            translate(ICON_CENTER - MARK_SIZE / 2, ICON_CENTER - MARK_SIZE / 2)
            scale(MARK_SIZE / SIZE_PX, MARK_SIZE / SIZE_PX)
            drawable.setBounds(0, 0, SIZE_PX, SIZE_PX)
            drawable.draw(this)
        }
    }

    private companion object {
        const val TAG = "LevelBadge"

        /** 合成した画像の長辺の最大の長さ */
        const val SIZE_PX = 800

        /**
         * 印の形と位置（画像の短辺に対する割合）。丸の中心は、Android Auto が地図の横の再生パネルでアートに重ねる promezzo の
         * アイコン（Desktop Head Unit での実測で半径 0.086）の中心に合わせ、丸でアイコンを囲む。
         */
        const val ICON_CENTER = 0.870f
        const val CIRCLE_RADIUS = 0.109f
        const val BAR_HEIGHT = 0.124f
        const val BAR_LEFT = 0.536f
        const val BAR_LEFT_HIGH = 0.512f
        const val BAR_CORNER = 0.036f
        const val OUTLINE = 0.009f
        const val TEXT_SIZE = 0.10f
        const val TEXT_MARGIN = 0.012f

        /** アイコンが重ならない画面（全画面の再生画面など）で、丸の中に出るマーク。重なったときに見えない大きさにする */
        const val MARK_SIZE = 0.11f

        const val BADGE_COLOR = 0xFF141414.toInt()

        /** アルバムアートがない曲の画像の背景と、音符の大きさ（一辺に対する割合） */
        const val PLACEHOLDER_COLOR = 0xFF929795.toInt()
        const val PLACEHOLDER_NOTE_SIZE = 0.5f
    }
}

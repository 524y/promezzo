package app.promezzo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.promezzo.GainGraphState
import app.promezzo.R
import app.promezzo.dsp.GainGraph
import app.promezzo.dsp.ZoomWindow

/** 音量のグラフの縦軸の範囲（LUFS） */
private const val LOUDNESS_MIN = -54f
private const val LOUDNESS_MAX = 0f

/** ゲインのグラフの縦軸の範囲（dB） */
private const val GAIN_MIN = -12f
private const val GAIN_MAX = 18f

/**
 * 再生中の曲の音量とゲインのグラフ。通しと拡大の 2 段で、縦線が再生位置（[positionMs]。シークバーの操作中は移動先の位置）。
 *
 * - 通し：曲全体の音量。拡大している範囲を枠で示す。タップか左右のスワイプで、指の位置を拡大する
 * - 拡大：[window] の範囲の音量と、ゲイン（ゲイン曲線と、実際にかけたゲインの記録）。0 dB の線を引く。左右のスワイプで範囲を前後に送る
 *
 * 操作で選んだ範囲の中央の位置（ミリ秒）を [onInspect] に渡す。null なら操作を受け付けない。
 *
 * 音量は元の音量（灰色）とゲイン曲線をかけた後の音量（主色）、目標（点線）を描く。
 * 処理の強さが OFF のときは、処理後の音量が元の音量に重なり、ゲイン曲線は 0 dB になる。目標は出さない。
 * 実際にかけたゲインは、再生位置までの部分だけを描く。未解析の曲は実際のゲインだけを描く。解析が途中の曲は、解析が済んだ位置に縦の点線を引く。
 */
@Composable
fun GainGraphView(
    state: GainGraphState,
    positionMs: Long,
    window: ZoomWindow,
    onInspect: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val inputColor = colors.onSurfaceVariant.copy(alpha = 0.45f)
    val outputColor = colors.primary
    val curveColor = colors.tertiary.copy(alpha = 0.6f)
    val guideColor = colors.outline
    val playheadColor = colors.onSurface
    val windowColor = colors.secondary
    val graph = state.graph
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val position = positionMs / duration
    val whole = Span(0f, 1f)
    val zoom = Span(window.startMs / duration, window.endMs / duration)

    fun DrawScope.drawLoudness(g: GainGraph?, span: Span) {
        fun y(lufs: Float) = size.height * (1 - (lufs.coerceIn(LOUDNESS_MIN, LOUDNESS_MAX) - LOUDNESS_MIN) / (LOUDNESS_MAX - LOUDNESS_MIN))
        state.targetLufs?.let { drawHorizontal(y(it.toFloat()), guideColor, dashed = true) }
        if (g != null) {
            drawSeries(g.inputLufs, span, inputColor, ::y)
            drawSeries(g.outputLufs, span, outputColor, ::y)
            if (g.analyzedFraction < 1f) drawVertical(g.analyzedFraction, span, guideColor, dashed = true)
        }
        drawVertical(position, span, playheadColor, dashed = false)
    }

    // pointerInput を作り直さずに、最新の曲の長さと処理を使う
    val currentInspect by rememberUpdatedState(onInspect)
    val currentDuration by rememberUpdatedState(state.durationMs)
    val currentWindow by rememberUpdatedState(window)
    // 画面の端から始めたスワイプが「戻る」の操作にならないようにする
    val gestureArea = if (onInspect != null) Modifier.systemGestureExclusion() else Modifier
    val overviewGestures = Modifier
        .pointerInput(Unit) {
            detectTapGestures { currentInspect?.invoke(positionToMs(it.x, size.width, currentDuration)) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { currentInspect?.invoke(positionToMs(it.x, size.width, currentDuration)) },
            ) { change, _ -> currentInspect?.invoke(positionToMs(change.position.x, size.width, currentDuration)) }
        }
    val zoomGestures = Modifier.pointerInput(Unit) {
        // 再描画の前に続けて届いた移動量も反映できるよう、スワイプ中の位置をここで持つ
        var center = 0L
        detectHorizontalDragGestures(
            onDragStart = { center = currentWindow.centerMs },
        ) { _, dx ->
            center = currentWindow.scrolledCenterMs(center, dx / size.width, currentDuration)
            currentInspect?.invoke(center)
        }
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Legend(stringResource(R.string.graph_original), inputColor)
            Legend(stringResource(R.string.graph_processed), outputColor)
            if (state.targetLufs != null) Legend(stringResource(R.string.graph_target), guideColor)
            when {
                graph == null -> Text(stringResource(R.string.not_analyzed), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                state.targetLufs == null -> Text(stringResource(R.string.graph_no_processing), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        Canvas(
            Modifier.fillMaxWidth().padding(top = 2.dp).height(40.dp).then(gestureArea).then(overviewGestures),
        ) {
            drawLoudness(graph, whole)
            val left = size.width * zoom.from
            val frame = Size(size.width * (zoom.to - zoom.from), size.height)
            drawRect(windowColor.copy(alpha = 0.15f), Offset(left, 0f), frame)
            drawRect(windowColor, Offset(left, 0f), frame, style = Stroke(width = 1.dp.toPx()))
        }
        Text(
            stringResource(R.string.graph_zoom, formatDuration(window.startMs), formatDuration(window.endMs)),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Canvas(Modifier.fillMaxWidth().padding(top = 2.dp).height(56.dp).then(gestureArea).then(zoomGestures)) {
            clipRect { drawLoudness(state.zoomGraph, zoom) }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.graph_gain), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            if (graph != null) Legend(stringResource(R.string.graph_curve), curveColor)
            Legend(state.gainDb?.let { stringResource(R.string.graph_applied_value, formatDb(it)) } ?: stringResource(R.string.graph_applied), outputColor)
            Text(
                stringResource(R.string.graph_gain_range, GAIN_MIN.toInt(), GAIN_MAX.toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 2.dp).height(32.dp).then(gestureArea).then(zoomGestures)) {
            fun y(db: Float) = size.height * (1 - (db.coerceIn(GAIN_MIN, GAIN_MAX) - GAIN_MIN) / (GAIN_MAX - GAIN_MIN))
            clipRect {
                drawHorizontal(y(0f), guideColor, dashed = true)
                state.zoomGraph?.let { drawSeries(it.gainDb, zoom, curveColor, ::y) }
                // 位置を戻したときに、これから再生する部分に前回の記録を出さないよう、再生位置までを描く
                clipRect(right = (size.width * zoom.toX(position)).coerceIn(0f, size.width)) {
                    drawSeries(state.history, zoom, outputColor, ::y)
                }
                drawVertical(position, zoom, playheadColor, dashed = false)
            }
        }
    }
}

/** 通しのグラフの横の位置 [x] に当たる、曲の中の時刻（ミリ秒）。 */
private fun positionToMs(x: Float, width: Int, durationMs: Long): Long =
    if (width <= 0) 0 else (x / width * durationMs).toLong().coerceIn(0, durationMs)

/** 横軸に表示する範囲（曲全体に対する割合）。 */
private class Span(val from: Float, val to: Float) {
    operator fun contains(fraction: Float) = fraction in from..to

    /** 曲全体に対する割合を、表示する幅に対する割合に変換する。 */
    fun toX(fraction: Float): Float = if (to > from) (fraction - from) / (to - from) else 0f
}

@Composable
private fun Legend(label: String, color: Color) {
    Canvas(Modifier.width(12.dp).height(8.dp)) {
        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx())
    }
    Spacer(Modifier.width(4.dp))
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(10.dp))
}

/** 値の列（曲全体の分）のうち、[span] の範囲を折れ線で描く。NaN の区間は線を切る。 */
private fun DrawScope.drawSeries(values: FloatArray, span: Span, color: Color, y: (Float) -> Float) {
    if (values.isEmpty() || span.to <= span.from) return
    val n = values.size
    val step = size.width / (n * (span.to - span.from))
    val path = Path()
    var drawing = false
    // 範囲の端まで線がつながるよう、前後 1 区間ずつ多く描く
    val first = ((span.from * n).toInt() - 1).coerceAtLeast(0)
    val last = ((span.to * n).toInt() + 1).coerceAtMost(n - 1)
    for (i in first..last) {
        val v = values[i]
        if (v.isNaN()) {
            drawing = false
            continue
        }
        val x = size.width * span.toX((i + 0.5f) / n)
        if (drawing) {
            path.lineTo(x, y(v))
        } else {
            // 前後が NaN の 1 点だけの区間も見えるよう、区間の幅の線にする
            path.moveTo(x - step / 2, y(v))
            path.lineTo(x, y(v))
            drawing = true
        }
    }
    drawPath(path, color, style = Stroke(width = 1.5.dp.toPx()))
}

private fun DrawScope.drawHorizontal(y: Float, color: Color, dashed: Boolean) {
    drawLine(
        color,
        Offset(0f, y),
        Offset(size.width, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null,
    )
}

/** 曲全体に対する割合 [fraction] の位置に縦線を引く。[span] の外なら引かない。 */
private fun DrawScope.drawVertical(fraction: Float, span: Span, color: Color, dashed: Boolean) {
    if (fraction !in span) return
    val x = size.width * span.toX(fraction)
    drawLine(
        color,
        Offset(x, 0f),
        Offset(x, size.height),
        strokeWidth = 1.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
    )
}

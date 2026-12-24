package app.promezzo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.promezzo.GainGraphState

/** 音量のグラフの縦軸の範囲（LUFS） */
private const val LOUDNESS_MIN = -54f
private const val LOUDNESS_MAX = 0f

/** ゲインのグラフの縦軸の範囲（dB） */
private const val GAIN_MIN = -12f
private const val GAIN_MAX = 18f

/**
 * 再生中の曲の音量とゲインのグラフ。横軸は曲全体で、縦線が再生位置。
 *
 * - 上段：元の音量（灰色）とゲイン曲線をかけた後の音量（主色）、目標（点線）、ブースト過大の位置（上端の三角形）
 * - 下段：ゲイン曲線（薄い線）と、実際にかけたゲインの記録（主色）。0 dB の線を引く
 *
 * 処理の強さが 0 のときは、処理後の音量が元の音量に重なり、ゲイン曲線は 0 dB になる。目標とブースト過大は出さない。
 * 未解析の曲は上段を描かず、下段の実際のゲインだけを描く。解析が途中の曲は、解析が済んだ位置に縦の点線を引く。
 */
@Composable
fun GainGraphView(state: GainGraphState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val inputColor = colors.onSurfaceVariant.copy(alpha = 0.45f)
    val outputColor = colors.primary
    val curveColor = colors.tertiary.copy(alpha = 0.6f)
    val guideColor = colors.outline
    val playheadColor = colors.onSurface
    val overBoostColor = colors.error
    val graph = state.graph

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Legend("元の音量", inputColor)
            Legend("処理後", outputColor)
            if (state.targetLufs != null) Legend("目標", guideColor)
            when {
                graph == null -> Text("未解析", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                state.targetLufs != null -> OverBoostLegend(graph.overBoost.size, overBoostColor)
                else -> Text("処理なし", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        if (graph != null) {
            Canvas(Modifier.fillMaxWidth().height(56.dp).padding(top = 2.dp)) {
                fun y(lufs: Float) = size.height * (1 - (lufs.coerceIn(LOUDNESS_MIN, LOUDNESS_MAX) - LOUDNESS_MIN) / (LOUDNESS_MAX - LOUDNESS_MIN))
                state.targetLufs?.let { drawHorizontal(y(it.toFloat()), guideColor, dashed = true) }
                drawSeries(graph.inputLufs, inputColor, ::y)
                drawSeries(graph.outputLufs, outputColor, ::y)
                if (graph.analyzedFraction < 1f) drawVertical(graph.analyzedFraction, guideColor, dashed = true)
                graph.overBoost.forEach { drawMark(size.width * it, overBoostColor) }
                drawVertical(state.position, playheadColor, dashed = false)
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ゲイン", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            if (graph != null) Legend("曲線", curveColor)
            Legend("実際", outputColor)
            Text(
                "${GAIN_MIN.toInt()}〜+${GAIN_MAX.toInt()} dB",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(32.dp).padding(top = 2.dp)) {
            fun y(db: Float) = size.height * (1 - (db.coerceIn(GAIN_MIN, GAIN_MAX) - GAIN_MIN) / (GAIN_MAX - GAIN_MIN))
            drawHorizontal(y(0f), guideColor, dashed = true)
            graph?.let { drawSeries(it.gainDb, curveColor, ::y) }
            drawSeries(state.history, outputColor, ::y)
            drawVertical(state.position, playheadColor, dashed = false)
        }
    }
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

@Composable
private fun OverBoostLegend(count: Int, color: Color) {
    Canvas(Modifier.width(8.dp).height(8.dp)) { drawMark(size.width / 2, color) }
    Spacer(Modifier.width(4.dp))
    Text(
        "ブースト過大 $count か所",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** [x] の位置の上端に、下向きの三角形を描く。 */
private fun DrawScope.drawMark(x: Float, color: Color) {
    val half = 4.dp.toPx()
    val path = Path().apply {
        moveTo(x - half, 0f)
        lineTo(x + half, 0f)
        lineTo(x, 7.dp.toPx())
        close()
    }
    drawPath(path, color)
}

/** 値の列を折れ線で描く。NaN の区間は線を切る。 */
private fun DrawScope.drawSeries(values: FloatArray, color: Color, y: (Float) -> Float) {
    if (values.isEmpty()) return
    val step = size.width / values.size
    val path = Path()
    var drawing = false
    for (i in values.indices) {
        val v = values[i]
        if (v.isNaN()) {
            drawing = false
            continue
        }
        val x = (i + 0.5f) * step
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

private fun DrawScope.drawVertical(fraction: Float, color: Color, dashed: Boolean) {
    val x = size.width * fraction.coerceIn(0f, 1f)
    drawLine(
        color,
        Offset(x, 0f),
        Offset(x, size.height),
        strokeWidth = 1.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
    )
}

package app.promezzo.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.promezzo.analysis.AnalysisLabel
import app.promezzo.library.Track

/** 曲の一覧のうち、解析が済んだ曲の数の表示（「解析済み」「解析 3/8 曲」「未解析」）。 */
fun analysisLabel(tracks: List<Track>, analyzed: Set<String>): String =
    AnalysisLabel.of(tracks.count { it.id.toString() in analyzed }, tracks.size)

/** 曲の行の曲名の色。再生中・一時停止中の曲は、再生キューの画面と同じ色で示す。 */
@Composable
fun trackTitleColor(current: Boolean): Color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified

/** 曲の行の右端：再生中・一時停止中の曲の印、解析済みの印、長さ、キューに追加するメニュー。 */
@Composable
fun TrackTrailing(track: Track, analyzed: Set<String>, current: Boolean, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (current) {
            Icon(AppIcons.Play, contentDescription = "現在の曲", tint = MaterialTheme.colorScheme.primary)
        }
        if (track.id.toString() in analyzed) {
            Icon(
                AppIcons.Check,
                contentDescription = "解析済み",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(formatDuration(track.durationMs))
        QueueMenu(onPlay = null, onAdd = onAdd)
    }
}

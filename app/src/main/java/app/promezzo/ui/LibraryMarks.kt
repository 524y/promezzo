package app.promezzo.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.library.Track
import app.promezzo.resume.AnalysisLabel
import app.promezzo.resume.ResumePoint

/** 曲の一覧のうち、解析が済んだ曲の数の表示（「解析済み」「解析 3/8 曲」「未解析」）。 */
fun analysisLabel(tracks: List<Track>, analyzed: Set<String>): String =
    AnalysisLabel.of(tracks.count { it.id.toString() in analyzed }, tracks.size)

/** 一覧で、聴きかけの作品に付ける印。 */
const val IN_PROGRESS_LABEL = "聴きかけ"

/** 曲の行の右端：解析済みの印と長さ。 */
@Composable
fun TrackTrailing(track: Track, analyzed: Set<String>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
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
    }
}

/** 「続きから再生：第2楽章 3:12」のボタン。 */
@Composable
fun ResumeButton(trackName: String, point: ResumePoint, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Icon(AppIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "続きから再生：$trackName ${formatDuration(point.positionMs)}",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

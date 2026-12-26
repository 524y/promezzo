package app.promezzo.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.promezzo.R
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.LibraryText
import app.promezzo.library.ResourceLibraryText
import app.promezzo.library.Track

/** 一覧の文言。車の画面と同じものを使う。 */
@Composable
fun libraryText(): LibraryText {
    val resources = LocalResources.current
    return remember(resources) { ResourceLibraryText(resources) }
}

/** アルバムや演奏の、音源の種類の表示。わからなければ null */
@Composable
fun formatSummary(tracks: List<Track>): String? {
    val summary = AudioFormatLabel.summary(tracks) ?: return null
    val labels = summary.labels.joinToString(stringResource(R.string.format_separator))
    return if (summary.more) stringResource(R.string.format_more, labels) else labels
}

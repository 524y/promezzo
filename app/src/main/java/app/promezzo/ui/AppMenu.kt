package app.promezzo.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.promezzo.R

/** Build ワークフローの publish-test ジョブがアップロードする、最新のお試し版 */
private const val TEST_BUILD_URL = "https://github.com/524y/promezzo/releases/download/test/promezzo-test.zip"
private const val LATEST_RELEASE_URL = "https://github.com/524y/promezzo/releases/latest"

/**
 * 最初の画面の右上の「⋮」のメニュー。ダウンロードはブラウザで行うので、通信とインストールの権限は使わない。
 *
 * @param onNoBrowser リンクを開けるアプリがなかった
 */
@Composable
fun AppMenu(onNoBrowser: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // お試し版の versionName は正式版と同じことがあるので、ビルドのたびに増える versionCode も表示する
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    fun browse(url: String) {
        open = false
        if (!context.openInBrowser(url)) onNoBrowser()
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(AppIcons.MoreVert, contentDescription = stringResource(R.string.app_menu)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.download_test_build)) }, onClick = { browse(TEST_BUILD_URL) })
            DropdownMenuItem(text = { Text(stringResource(R.string.view_latest_release)) }, onClick = { browse(LATEST_RELEASE_URL) })
            HorizontalDivider()
            Text(
                stringResource(R.string.app_version, version.versionName.orEmpty(), version.longVersionCode.toString()),
                Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun Context.openInBrowser(url: String): Boolean =
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

package app.promezzo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.promezzo.R

/**
 * 一覧の行の「⋮」のメニュー。
 *
 * @param onPlay キューをクリアして先頭から再生する。null なら出さない（曲の行は、押すとその曲から再生するため）
 * @param onAdd キューの最後に追加する
 * @param onOpenAlbum アルバムを開く。null なら出さない（アルバムの一覧や、アルバムの画面の中の行）
 */
@Composable
fun QueueMenu(onPlay: (() -> Unit)?, onAdd: () -> Unit, onOpenAlbum: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(AppIcons.MoreVert, contentDescription = stringResource(R.string.queue_menu)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onPlay != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.play)) }, onClick = { open = false; onPlay() })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.add_to_queue)) }, onClick = { open = false; onAdd() })
            if (onOpenAlbum != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.open_album)) }, onClick = { open = false; onOpenAlbum() })
            }
        }
    }
}

/** アルバムと演奏の画面の上部の「再生」と「キューに追加」のボタン。 */
@Composable
fun QueueButtons(onPlay: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onPlay, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.play)) }
        OutlinedButton(onClick = onAdd, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.add_to_queue)) }
    }
}

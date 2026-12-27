package app.promezzo.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.promezzo.library.WorkKind

/**
 * 曲種のチップの下に、選んだ曲種の項目だけを表示する一覧。
 *
 * @param kindsOf 項目の曲種。複数あれば、どれを選んでも表示する
 * @param chosenState 選んだ曲種（すべてを表示するときは null）
 * @param content 表示する項目を一覧に追加する
 */
@Composable
fun <T> KindFilteredList(
    all: List<T>,
    kindsOf: (T) -> Set<WorkKind>,
    listState: LazyListState,
    chosenState: MutableState<WorkKind?>,
    content: LazyListScope.(List<T>) -> Unit,
) {
    var chosen by chosenState
    val available = remember(all) { WorkKind.entries.filter { kind -> all.any { kind in kindsOf(it) } } }
    // 曲の削除で、選んでいた曲種の項目がなくなったときは、すべてを表示する
    val selected = chosen?.takeIf { it in available }
    val shown = remember(all, selected) { if (selected == null) all else all.filter { selected in kindsOf(it) } }
    Column {
        KindChips(available, selected) {
            chosen = it
            listState.requestScrollToItem(0)
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) { content(shown) }
    }
}

/**
 * 一覧を曲種で絞り込むチップ。選んでいるチップをもう一度押すと、すべてを表示する。
 *
 * @param available 一覧にある曲種。1 つだけなら絞り込んでも変わらないので、チップを出さない
 * @param onSelect 選んだ曲種。すべてを表示するときは null
 */
@Composable
private fun KindChips(available: List<WorkKind>, selected: WorkKind?, onSelect: (WorkKind?) -> Unit) {
    if (available.size < 2) return
    val text = libraryText()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        available.forEach { kind ->
            FilterChip(
                selected = kind == selected,
                onClick = { onSelect(kind.takeIf { it != selected }) },
                label = { Text(text.kind(kind)) },
            )
        }
    }
}

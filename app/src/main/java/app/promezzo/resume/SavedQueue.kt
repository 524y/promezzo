package app.promezzo.resume

/** 保存した再生キューの 1 曲。[workId] は作品の ID（[app.promezzo.playback.EXTRA_WORK_ID]）。 */
data class SavedItem(val mediaId: String, val workId: String?)

/**
 * 次回の起動時に戻す再生キュー（Android に依存しない）。
 *
 * @param index 再生中の曲の位置
 * @param positionMs 再生中の曲の中の位置
 */
data class SavedQueue(val items: List<SavedItem>, val index: Int, val positionMs: Long) {

    /**
     * 今もライブラリにある曲（[existing]）だけのキューにする。再生中の曲がなくなっていたら、
     * その後ろで最初に残っている曲の先頭（なければ最後に残っている曲の先頭）にする。残る曲がなければ null。
     */
    fun restore(existing: Set<String>): SavedQueue? {
        val kept = items.withIndex().filter { it.value.mediaId in existing }
        if (kept.isEmpty()) return null
        val sameIndex = kept.indexOfFirst { it.index == index }
        if (sameIndex >= 0) return SavedQueue(kept.map { it.value }, sameIndex, positionMs)
        val after = kept.indexOfFirst { it.index > index }
        return SavedQueue(kept.map { it.value }, if (after >= 0) after else kept.lastIndex, 0L)
    }

    /** 1 行目に位置、2 行目以降に曲（mediaId とタブと作品の ID）を並べた文字列。 */
    fun encode(): String = buildString {
        append(VERSION).append('\t').append(index).append('\t').append(positionMs)
        for (item in items) append('\n').append(item.mediaId).append('\t').append(item.workId.orEmpty())
    }

    companion object {
        private const val VERSION = 1

        fun decode(text: String): SavedQueue? {
            val lines = text.split('\n')
            val head = lines.first().split('\t')
            if (head.size != 3 || head[0].toIntOrNull() != VERSION) return null
            val index = head[1].toIntOrNull() ?: return null
            val position = head[2].toLongOrNull() ?: return null
            val items = lines.drop(1).map { line ->
                val parts = line.split('\t')
                if (parts.size != 2 || parts[0].isEmpty()) return null
                SavedItem(parts[0], parts[1].ifEmpty { null })
            }
            if (items.isEmpty() || index !in items.indices) return null
            return SavedQueue(items, index, position.coerceAtLeast(0))
        }
    }
}

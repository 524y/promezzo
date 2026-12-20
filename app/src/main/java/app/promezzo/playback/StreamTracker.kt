package app.promezzo.playback

/**
 * レンダラーのタイムスタンプ（レンダラー時刻）から、どの曲のどの位置の音かを求める。
 *
 * レンダラーは、曲（ストリーム）が切り替わるたびに [onStreamChanged] で開始時刻とオフセットを知らせる。
 * ギャップレス再生では次の曲を先読みするので、前の曲の音がまだ残っている間に次の曲の情報が届く。
 * そのため、最新の情報ではなく、バッファのタイムスタンプ以前に始まった最後のストリームを使う。
 *
 * レンダラーと AudioSink は同じスレッド（再生スレッド）で動くので、同期は不要。
 */
class StreamTracker {

    private class Entry(val startUs: Long, val offsetUs: Long, val mediaId: String)

    private val entries = ArrayDeque<Entry>()

    /** 曲内の位置 */
    data class Position(val mediaId: String, val positionUs: Long)

    fun onStreamChanged(startPositionUs: Long, offsetUs: Long, mediaId: String) {
        // シークで再生キューが作り直されると、レンダラー時刻が前に戻ることがある
        val last = entries.lastOrNull()
        if (last != null && startPositionUs <= last.startUs) entries.clear()
        entries.addLast(Entry(startPositionUs, offsetUs, mediaId))
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
    }

    fun clear() = entries.clear()

    fun resolve(timeUs: Long): Position? {
        val entry = entries.lastOrNull { it.startUs <= timeUs } ?: entries.firstOrNull() ?: return null
        return Position(entry.mediaId, (timeUs - entry.offsetUs).coerceAtLeast(0))
    }

    private companion object {
        const val MAX_ENTRIES = 8
    }
}

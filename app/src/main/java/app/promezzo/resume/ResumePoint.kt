package app.promezzo.resume

/**
 * 作品の演奏の、続きから再生する位置。
 *
 * @param mediaId 最後に聴いていた曲（楽章）
 * @param positionMs 曲の中の位置
 * @param updatedAtMs 記録した時刻（新しい順に並べるため）
 */
data class ResumePoint(val mediaId: String, val positionMs: Long, val updatedAtMs: Long)

/** 続きから再生する位置の記録のルール（Android に依存しない）。 */
object ResumeRules {
    /** 作品の最初の楽章で、ここより前の位置は記録しない（聴き始めただけとみなす） */
    const val MIN_POSITION_MS = 10_000L

    /** 続きから再生するとき、記録した位置からさかのぼる時間（前後のつながりがわかるように） */
    const val REWIND_MS = 5_000L

    /** 記録する件数の上限（古いものから削除する） */
    const val MAX_ENTRIES = 200

    fun shouldRecord(isFirstTrackOfWork: Boolean, positionMs: Long): Boolean =
        !isFirstTrackOfWork || positionMs >= MIN_POSITION_MS

    /** 続きから再生するときの開始位置。 */
    fun startPositionMs(point: ResumePoint): Long = (point.positionMs - REWIND_MS).coerceAtLeast(0)

    /** 上限を超えた分を、古いものから削除する。 */
    fun trim(points: Map<String, ResumePoint>): Map<String, ResumePoint> =
        if (points.size <= MAX_ENTRIES) {
            points
        } else {
            points.entries.sortedByDescending { it.value.updatedAtMs }.take(MAX_ENTRIES).associate { it.key to it.value }
        }

    fun encode(point: ResumePoint): String = "${point.mediaId},${point.positionMs},${point.updatedAtMs}"

    fun decode(text: String): ResumePoint? {
        val parts = text.split(',')
        if (parts.size != 3) return null
        val position = parts[1].toLongOrNull() ?: return null
        val updatedAt = parts[2].toLongOrNull() ?: return null
        return ResumePoint(parts[0], position, updatedAt)
    }

    /** [points] のうち、[workIds] の作品のもので最も新しいもの。 */
    fun latest(points: Map<String, ResumePoint>, workIds: Collection<String>): Pair<String, ResumePoint>? =
        workIds.mapNotNull { id -> points[id]?.let { id to it } }.maxByOrNull { it.second.updatedAtMs }
}

/** 曲の一覧のうち、解析が済んだ曲の数の表示（「解析済み」「解析 3/8 曲」「未解析」）。 */
object AnalysisLabel {
    fun of(analyzed: Int, total: Int): String = when {
        total > 0 && analyzed >= total -> "解析済み"
        analyzed > 0 -> "解析 $analyzed/$total 曲"
        else -> "未解析"
    }
}

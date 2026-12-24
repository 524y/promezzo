package app.promezzo.analysis

/** 曲の一覧のうち、解析が済んだ曲の数の表示（「解析済み」「解析 3/8 曲」「未解析」）。 */
object AnalysisLabel {
    fun of(analyzed: Int, total: Int): String = when {
        total > 0 && analyzed >= total -> "解析済み"
        analyzed > 0 -> "解析 $analyzed/$total 曲"
        else -> "未解析"
    }
}

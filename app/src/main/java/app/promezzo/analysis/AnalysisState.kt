package app.promezzo.analysis

/** 曲の一覧のうち、解析がどこまで済んだか。 */
enum class AnalysisState {
    DONE, PARTIAL, NONE;

    companion object {
        fun of(analyzed: Int, total: Int): AnalysisState = when {
            total > 0 && analyzed >= total -> DONE
            analyzed > 0 -> PARTIAL
            else -> NONE
        }
    }
}

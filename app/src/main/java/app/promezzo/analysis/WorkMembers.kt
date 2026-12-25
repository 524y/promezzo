package app.promezzo.analysis

/**
 * 作品の ID（[app.promezzo.library.Performance.id]）ごとの、作品のすべての曲。
 *
 * 再生キューに作品の一部の曲しかなくても、作品全体の強弱でゲインを決められるように、ライブラリを読み込んだときに設定し
 * （[app.promezzo.library.Library.load]）、再生サービスが使う（同じプロセスで動くため、シングルトンで共有する）。
 * 再生キューは、これを設定した後にしか作られない。
 */
object WorkMembers {
    @Volatile
    var byWork: Map<String, List<AnalysisTarget>> = emptyMap()

    /**
     * 再生キューにある作品だけを [byWork] から取り出す。
     *
     * 作品の ID はアルバムの中の順番で付くので、キューを作った後にアルバムの曲が増減すると、同じ ID が別の作品を指すことがある。
     * キューの曲がすべて含まれていない作品は、別の作品とみなして除く（作品の強弱は、キューの曲だけから求める）。
     *
     * @param works キューの曲ごとの作品の ID
     * @param mediaIds キューの曲ごとの mediaId
     */
    fun <T> ofQueue(
        byWork: Map<String, List<T>>,
        works: List<String?>,
        mediaIds: List<String>,
        mediaId: (T) -> String,
    ): Map<String, List<T>> {
        val queued = works.zip(mediaIds).groupBy({ it.first }, { it.second })
        return queued.entries.mapNotNull { (work, ids) ->
            val tracks = work?.let { byWork[it] } ?: return@mapNotNull null
            if (tracks.map(mediaId).containsAll(ids)) work to tracks else null
        }.toMap()
    }
}

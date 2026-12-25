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
}

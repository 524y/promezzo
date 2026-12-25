package app.promezzo.library

import android.content.Context
import app.promezzo.analysis.WorkMembers
import app.promezzo.analysis.analysisTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 端末内の曲と、それを分類した一覧。
 *
 * @property catalog 作曲家 → 作品 → 演奏 の一覧
 */
class Library(val tracks: List<Track>, val albums: List<Album>, val catalog: Catalog) {

    /** MediaStore の ID（MediaItem の mediaId）から曲への対応 */
    val tracksById: Map<String, Track> = tracks.associateBy { it.id.toString() }

    companion object {
        /**
         * 端末内の曲を読み込む。再生キューを作る前に、画面か再生サービスのどちらかが必ず呼ぶ
         * （作品全体の強弱を求めるための [WorkMembers] もここで設定する）。
         *
         * @param previous 前回読み込んだ結果。曲の追加、削除、変更がなければ、分類をやり直さずにこれを返す
         */
        suspend fun load(context: Context, previous: Library? = null): Library {
            val tracks = MediaStoreScanner(context).scan()
            return withContext(Dispatchers.Default) {
                // 並び順は決まっていないので、順番の違いは無視する
                if (previous != null && tracks.toSet() == previous.tracks.toSet()) return@withContext previous
                val albums = LibraryGrouping.groupIntoAlbums(tracks)
                val catalog = LibraryCatalog.build(albums)
                WorkMembers.byWork = catalog.segmentsByAlbum.values.flatten()
                    .associate { p -> p.id to p.tracks.map { it.analysisTarget() } }
                Library(tracks, albums, catalog)
            }
        }
    }
}

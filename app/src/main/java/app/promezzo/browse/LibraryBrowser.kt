package app.promezzo.browse

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import app.promezzo.R
import app.promezzo.library.Library
import app.promezzo.library.LibrarySearch
import app.promezzo.library.LibraryStore
import app.promezzo.library.ResourceLibraryText
import app.promezzo.playback.toMediaItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [BrowseTree] の一覧を、再生サービスから Android Auto に渡す MediaItem にする。 */
class LibraryBrowser(private val context: Context) {

    private val text = ResourceLibraryText(context.resources)
    private var library: Library? = null
    private var tree: BrowseTree? = null

    /** 検索語での再生に使う検索と、そのもとのライブラリ */
    private var search: Pair<Library, LibrarySearch>? = null

    /** 開いたことのある一覧と、そのときのライブラリ（権限がなくて読めなかったときは null） */
    private val opened = mutableMapOf<String, Library?>()

    /** 一覧の最上位の項目。すぐに返す必要があるので、ライブラリは読み込まない。 */
    fun root(): MediaItem = checkNotNull(BrowseTree.staticItem(BrowseTree.ROOT, text)).toMediaItem()

    suspend fun item(id: String): MediaItem? =
        (BrowseTree.staticItem(id, text) ?: tree()?.item(id))?.toMediaItem()

    /** [id] の項目を開いたときの一覧。[id] の項目がなければ null。 */
    suspend fun children(id: String): List<MediaItem>? {
        if (id == BrowseTree.ROOT) return BrowseTree.tabs(text).map { it.toMediaItem() }
        val tree = tree()
        opened[id] = library.takeIf { tree != null }
        val items = if (tree == null) listOf(BrowseTree.message(context.getString(R.string.car_no_permission))) else tree.children(id)
        // 合計が 256 KB を超えると、Media3 が後ろの項目を知らせずに切り捨てる
        Log.i(TAG, "一覧：${id.substringBefore('/')} ${items?.size ?: "なし"} 件")
        return items?.map { it.toMediaItem() }
    }

    /** 曲の項目 [id] を選んだときの再生キュー。曲が見つからなければ null。 */
    @OptIn(UnstableApi::class)
    suspend fun queueFrom(id: String): MediaItemsWithStartPosition? {
        val tree = tree() ?: return null
        val selection = tree.select(id) ?: return null
        return selection.toQueue(tree)
    }

    /** 検索語 [queries] を順に試して、最初に見つかったものの再生キュー。見つからなければ null。 */
    @OptIn(UnstableApi::class)
    suspend fun queueFromSearch(queries: List<String>): MediaItemsWithStartPosition? {
        val tree = tree() ?: return null
        val current = library ?: return null
        val playable = withContext(Dispatchers.Default) {
            val search = search?.takeIf { it.first === current }?.second
                ?: LibrarySearch(current.albums, current.catalog).also { search = current to it }
            queries.firstNotNullOfOrNull(search::findPlayable)
        }
        val selection = when (playable) {
            is LibrarySearch.Playable.InPerformance -> BrowseSelection.InPerformance(playable.performance, 0)
            is LibrarySearch.Playable.InAlbum -> BrowseSelection.InAlbum(playable.album, playable.index)
            null -> return null
        }
        return selection.toQueue(tree)
    }

    @OptIn(UnstableApi::class)
    private fun BrowseSelection.toQueue(tree: BrowseTree): MediaItemsWithStartPosition {
        val items = when (this) {
            is BrowseSelection.InAlbum -> album.toMediaItems(tree.catalog)
            is BrowseSelection.InPerformance -> performance.toMediaItems()
        }
        return MediaItemsWithStartPosition(items, index, 0L)
    }

    /** 開いたことのある一覧の ID。 */
    fun opened(): List<String> = opened.keys.toList()

    /** ライブラリが [current] に変わったときに、読み直しが必要な一覧の ID。 */
    fun outdated(current: Library): List<String> = opened.filterValues { it !== current }.keys.toList()

    /** 曲を読み込む権限がなければ null。 */
    private suspend fun tree(): BrowseTree? {
        if (!LibraryStore.hasPermission(context)) return null
        val current = LibraryStore.get(context)
        tree?.takeIf { library === current }?.let { return it }
        library = current
        return BrowseTree(current.albums, current.catalog, text).also { tree = it }
    }

    /** 一覧の大きさの上限に収まるよう、表示に使う値だけを入れる。 */
    private fun BrowseItem.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            // displayTitle があると、subtitle がそのまま 2 行目に表示される
            .setDisplayTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(!playable)
            .setIsPlayable(playable)
            .setArtworkUri(
                when (id) {
                    BrowseTree.COMPOSERS -> drawableUri(R.drawable.ic_tab_composers)
                    BrowseTree.ALBUMS -> drawableUri(R.drawable.ic_tab_albums)
                    BrowseTree.GENRES -> drawableUri(R.drawable.ic_tab_genres)
                    else -> artwork?.let(ArtworkProvider::uriOf)
                },
            )
        group?.let {
            metadata.setExtras(Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) })
        }
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build()
    }

    private fun drawableUri(@DrawableRes id: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(id))
        .appendPath(context.resources.getResourceEntryName(id))
        .build()

    private companion object {
        const val TAG = "LibraryBrowser"
    }
}

package app.promezzo.playback

import android.os.Bundle
import android.provider.MediaStore

/**
 * 音声での再生の依頼（検索語 [query] と [extras]）から、順に試す検索語を作る。検索語がなければ空。
 * 相手が曲名や演奏者を分けて渡したときは、元の検索語で見つからない場合に使う。
 */
fun voiceQueries(query: String?, extras: Bundle?): List<String> {
    if (query.isNullOrBlank()) return emptyList()
    val artist = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST).orEmpty()
    val names = listOf(MediaStore.EXTRA_MEDIA_TITLE, MediaStore.EXTRA_MEDIA_ALBUM)
        .mapNotNull { extras?.getString(it)?.ifBlank { null } }
    return (listOf(query) + names.map { "$artist $it" } + names).distinct()
}

/** 調査のためにログに出す、依頼の内容。 */
fun describeExtras(extras: Bundle?): String {
    if (extras == null) return "なし"
    @Suppress("DEPRECATION") // 型がわからない値も、そのまま文字列にする
    return extras.keySet().associateWith { extras.get(it) }.toString()
}

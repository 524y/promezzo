package app.promezzo.library

/**
 * 作曲家の別名の辞書。タグの表記ゆれ（姓名の順、生没年、ダイアクリティカルマーク、日本語名、姓だけ）を
 * 1 人の作曲家にまとめ、表示名（日本語）を決める。
 *
 * 照合には 2 つの方法がある：
 * - [findIn]：作曲家が書かれているとわかっている文字列（COMPOSER、ARTIST）から、含まれる作曲家を探す。
 * - [matchPiece]：曲名やアルバム名を区切った断片が、作曲家名そのものかを調べる（「Mozart」「F. グローフェ」）。
 *   断片の一部に作曲家名が含まれるだけ（「Variations on a Theme by Haydn」）では一致しない。
 */
object ComposerDirectory {

    data class Entry(val id: String, val displayName: String, val aliases: List<String>)

    private fun e(id: String, display: String, vararg aliases: String) = Entry(id, display, aliases.toList())

    /**
     * 別名は [TextNorm.fold] した形で照合する。ラテン文字の別名は単語の並びとして、
     * 仮名・漢字の別名は部分文字列として探す。曖昧な姓（Strauss、Scarlatti など）は姓だけの別名を持たない。
     */
    val entries: List<Entry> = listOf(
        e("bach-js", "バッハ", "johann sebastian bach", "j s bach", "js bach", "bach", "バッハ", "j s バッハ"),
        e("bach-cpe", "C. P. E. バッハ", "carl philipp emanuel bach", "c p e bach", "cpe bach", "c p e バッハ"),
        e("handel", "ヘンデル", "george frideric handel", "georg friedrich handel", "handel", "haendel", "ヘンデル"),
        e("vivaldi", "ヴィヴァルディ", "antonio vivaldi", "vivaldi", "ヴィヴァルディ", "ビバルディ", "ヴィバルディ"),
        e("corelli", "コレッリ", "arcangelo corelli", "corelli", "コレッリ", "コレルリ"),
        e("pachelbel", "パッヘルベル", "johann pachelbel", "pachelbel", "パッヘルベル"),
        e("telemann", "テレマン", "georg philipp telemann", "telemann", "テレマン"),
        e("purcell", "パーセル", "henry purcell", "purcell", "パーセル"),
        e("albinoni", "アルビノーニ", "tomaso albinoni", "albinoni", "アルビノーニ"),
        e("haydn", "ハイドン", "joseph haydn", "franz joseph haydn", "haydn", "ハイドン"),
        e("mozart", "モーツァルト", "wolfgang amadeus mozart", "w a mozart", "wa mozart", "mozart", "モーツァルト", "モーツアルト"),
        e("beethoven", "ベートーヴェン", "ludwig van beethoven", "beethoven", "ベートーヴェン", "ベートーベン"),
        e("schubert", "シューベルト", "franz schubert", "schubert", "シューベルト"),
        e("weber", "ウェーバー", "carl maria von weber", "ウェーバー"),
        e("rossini", "ロッシーニ", "gioachino rossini", "gioacchino rossini", "rossini", "ロッシーニ"),
        e("berlioz", "ベルリオーズ", "hector berlioz", "berlioz", "ベルリオーズ"),
        e("mendelssohn", "メンデルスゾーン", "felix mendelssohn", "felix mendelssohn bartholdy", "mendelssohn", "メンデルスゾーン"),
        e("chopin", "ショパン", "frederic chopin", "fryderyk chopin", "chopin", "ショパン"),
        e("schumann", "シューマン", "robert schumann", "schumann", "シューマン"),
        e("liszt", "リスト", "franz liszt", "liszt", "フランツ リスト"),
        e("wagner", "ワーグナー", "richard wagner", "wagner", "ワーグナー", "ヴァーグナー"),
        e("verdi", "ヴェルディ", "giuseppe verdi", "verdi", "ヴェルディ"),
        e("smetana", "スメタナ", "bedrich smetana", "smetana", "スメタナ"),
        e("bruckner", "ブルックナー", "anton bruckner", "bruckner", "ブルックナー"),
        e("brahms", "ブラームス", "johannes brahms", "brahms", "ブラームス"),
        e("strauss-j2", "ヨハン・シュトラウス 2 世", "johann strauss ii", "johann strauss jr", "johann strauss", "ヨハン シュトラウス"),
        e("strauss-r", "リヒャルト・シュトラウス", "richard strauss", "r strauss", "リヒャルト シュトラウス"),
        e("saint-saens", "サン＝サーンス", "camille saint saens", "saint saens", "サン サーンス", "サンサーンス"),
        e("bizet", "ビゼー", "georges bizet", "bizet", "ビゼー"),
        e("bruch", "ブルッフ", "max bruch", "bruch", "ブルッフ"),
        e("mussorgsky", "ムソルグスキー", "modest mussorgsky", "mussorgsky", "moussorgsky", "ムソルグスキー"),
        e("tchaikovsky", "チャイコフスキー", "pyotr ilyich tchaikovsky", "pyotr il yich tchaikovsky", "peter ilyich tchaikovsky",
            "tchaikovsky", "tschaikowsky", "chaikovsky", "チャイコフスキー"),
        e("dvorak", "ドヴォルザーク", "antonin dvorak", "dvorak", "ドヴォルザーク", "ドヴォルジャーク", "ドボルザーク", "ドボルジャーク"),
        e("janacek", "ヤナーチェク", "leos janacek", "janacek", "ヤナーチェク"),
        e("grieg", "グリーグ", "edvard grieg", "grieg", "グリーグ"),
        e("rimsky-korsakov", "リムスキー＝コルサコフ", "nikolai rimsky korsakov", "rimsky korsakov", "リムスキー コルサコフ"),
        e("faure", "フォーレ", "gabriel faure", "faure", "フォーレ"),
        e("elgar", "エルガー", "edward elgar", "elgar", "エルガー"),
        e("puccini", "プッチーニ", "giacomo puccini", "puccini", "プッチーニ"),
        e("mahler", "マーラー", "gustav mahler", "mahler", "マーラー"),
        e("debussy", "ドビュッシー", "claude debussy", "debussy", "ドビュッシー"),
        e("satie", "サティ", "erik satie", "satie", "サティ"),
        e("sibelius", "シベリウス", "jean sibelius", "sibelius", "シベリウス"),
        e("nielsen", "ニールセン", "carl nielsen", "ニールセン"),
        e("rachmaninoff", "ラフマニノフ", "sergei rachmaninoff", "sergei rachmaninov", "rachmaninoff", "rachmaninov", "ラフマニノフ"),
        e("holst", "ホルスト", "gustav holst", "holst", "ホルスト"),
        e("ravel", "ラヴェル", "maurice ravel", "ravel", "ラヴェル"),
        e("respighi", "レスピーギ", "ottorino respighi", "respighi", "レスピーギ"),
        e("bartok", "バルトーク", "bela bartok", "bartok", "バルトーク"),
        e("stravinsky", "ストラヴィンスキー", "igor stravinsky", "stravinsky", "ストラヴィンスキー", "ストラビンスキー"),
        e("prokofiev", "プロコフィエフ", "sergei prokofiev", "prokofiev", "prokofieff", "プロコフィエフ"),
        e("gershwin", "ガーシュウィン", "george gershwin", "gershwin", "ガーシュウィン", "ガーシュイン"),
        e("grofe", "グローフェ", "ferde grofe", "grofe", "グローフェ"),
        e("orff", "オルフ", "carl orff", "orff", "オルフ"),
        e("shostakovich", "ショスタコーヴィチ", "dmitri shostakovich", "shostakovich", "schostakowitsch", "ショスタコーヴィチ", "ショスタコービッチ"),
        e("khachaturian", "ハチャトゥリアン", "aram khachaturian", "khachaturian", "ハチャトゥリアン"),
        e("barber", "バーバー", "samuel barber", "バーバー"),
        e("copland", "コープランド", "aaron copland", "copland", "コープランド"),
        e("britten", "ブリテン", "benjamin britten", "britten", "ブリテン"),
        e("bernstein", "バーンスタイン", "leonard bernstein"),
        e("piazzolla", "ピアソラ", "astor piazzolla", "piazzolla", "ピアソラ"),
        e("part", "ペルト", "arvo part", "ペルト"),
        e("takemitsu", "武満徹", "toru takemitsu", "takemitsu", "武満徹", "武満 徹"),
        e("tan-dun", "タン・ドゥン", "tan dun", "タン ドゥン"),
        e("vaughan-williams", "ヴォーン・ウィリアムズ", "ralph vaughan williams", "vaughan williams", "ヴォーン ウィリアムズ"),
        e("franck", "フランク", "cesar franck", "セザール フランク"),
        e("borodin", "ボロディン", "alexander borodin", "borodin", "ボロディン"),
        e("paganini", "パガニーニ", "niccolo paganini", "paganini", "パガニーニ"),
        e("offenbach", "オッフェンバック", "jacques offenbach", "offenbach", "オッフェンバック"),
        e("kodaly", "コダーイ", "zoltan kodaly", "kodaly", "コダーイ"),
        e("williams-j", "ジョン・ウィリアムズ", "john williams", "ジョン ウィリアムズ"),
        // ミュージカルの作詞家と作曲家の 2 人組。タグでは「Lerner / Loewe」のように 2 人を併記する
        e("lerner-loewe", "ラーナー＆ロウ", "lerner loewe", "lerner and loewe", "alan jay lerner frederick loewe"),
    )

    private class Alias(val entry: Entry, val folded: String, val tokens: List<String>, val latin: Boolean)

    /** 長い別名から先に照合する（「c p e bach」を「bach」より先に）。 */
    private val aliases: List<Alias> = entries
        .flatMap { entry ->
            entry.aliases.map { a ->
                val folded = TextNorm.fold(a)
                Alias(entry, folded, folded.split(' '), folded.all { it.code < 0x3000 })
            }
        }
        .sortedByDescending { it.folded.length }

    private val byId = entries.associateBy { it.id }

    fun entry(id: String): Entry? = byId[id]

    /**
     * 作曲家が書かれている文字列（COMPOSER、ARTIST）に含まれる作曲家を、見つかった順に返す。
     * 「Beethoven, Ludwig Van (1770 - 1827)/Ludwig Van Beethoven」は 1 人、「シベリウス＆ブルッフ」は 2 人になる。
     */
    fun findIn(text: String): List<Entry> {
        var folded = TextNorm.fold(text)
        val found = mutableListOf<Pair<Int, Entry>>()
        for (alias in aliases) {
            val pos = indexOfAlias(folded, alias)
            if (pos < 0) continue
            if (found.none { it.second == alias.entry }) found += pos to alias.entry
            // 見つかった部分を消して、短い別名（「bach」など）が同じ箇所で別の作曲家に一致しないようにする
            folded = folded.replaceRange(pos, pos + alias.folded.length, " ".repeat(alias.folded.length))
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    /**
     * 断片が作曲家名そのものなら、その作曲家を返す。名前の前のイニシャル（「F. 」「J.S.」）は無視する。
     * 断片に余計な語が含まれる場合は null。
     */
    fun matchPiece(piece: String): Entry? {
        val folded = TextNorm.fold(piece)
        if (folded.isEmpty()) return null
        val tokens = folded.split(' ')
        // 前のイニシャル（1〜2 文字のラテン文字の語）を取り除く
        val start = tokens.indexOfFirst { !(it.length <= 2 && it.all { c -> c in 'a'..'z' }) }
        if (start < 0) return null
        val rest = tokens.drop(start).joinToString(" ")
        for (candidate in listOf(folded, rest)) {
            aliases.firstOrNull { it.folded == candidate }?.let { return it.entry }
        }
        return null
    }

    private fun indexOfAlias(folded: String, alias: Alias): Int {
        if (!alias.latin) return folded.indexOf(alias.folded)
        // ラテン文字の別名は、単語の境目で一致する場合だけ
        var from = 0
        while (true) {
            val pos = folded.indexOf(alias.folded, from)
            if (pos < 0) return -1
            val end = pos + alias.folded.length
            val beforeOk = pos == 0 || !folded[pos - 1].isLetterOrDigit()
            val afterOk = end == folded.length || !folded[end].isLetterOrDigit()
            if (beforeOk && afterOk) return pos
            from = pos + 1
        }
    }
}

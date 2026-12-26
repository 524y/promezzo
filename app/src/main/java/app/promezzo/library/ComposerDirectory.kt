package app.promezzo.library

/**
 * 作曲家の別名の辞書。タグの表記ゆれ（姓名の順、生没年、ダイアクリティカルマーク、日本語名、姓だけ）を
 * 1 人の作曲家にまとめ、日本語と英語の表示名を決める。
 *
 * 照合には 2 つの方法がある：
 * - [findIn]：作曲家が書かれているとわかっている文字列（COMPOSER、ARTIST）から、含まれる作曲家を探す。
 * - [matchPiece]：曲名やアルバム名を区切った断片が、作曲家名そのものかを調べる（「Mozart」「F. グローフェ」）。
 *   断片の一部に作曲家名が含まれるだけ（「Variations on a Theme by Haydn」）では一致しない。
 */
object ComposerDirectory {

    /**
     * @property japaneseName 日本語の画面での表示名
     * @property englishName 英語の画面での表示名。名前の順に並べたときに姓で探せるよう、名も出すときは姓を先にする
     */
    data class Entry(val id: String, val japaneseName: String, val englishName: String, val aliases: List<String>)

    private fun e(id: String, japanese: String, english: String, vararg aliases: String) = Entry(id, japanese, english, aliases.toList())

    /**
     * 別名は [TextNorm.fold] した形で照合する。ラテン文字の別名は単語の並びとして、
     * 仮名・漢字の別名は部分文字列として探す。曖昧な姓（Strauss、Scarlatti など）は姓だけの別名を持たない。
     */
    val entries: List<Entry> = listOf(
        e("bach-js", "バッハ", "Bach", "johann sebastian bach", "j s bach", "js bach", "bach", "バッハ", "j s バッハ"),
        e("bach-cpe", "C. P. E. バッハ", "Bach, C. P. E.", "carl philipp emanuel bach", "c p e bach", "cpe bach", "c p e バッハ"),
        e("handel", "ヘンデル", "Handel", "george frideric handel", "georg friedrich handel", "handel", "haendel", "ヘンデル"),
        e("vivaldi", "ヴィヴァルディ", "Vivaldi", "antonio vivaldi", "vivaldi", "ヴィヴァルディ", "ビバルディ", "ヴィバルディ"),
        e("corelli", "コレッリ", "Corelli", "arcangelo corelli", "corelli", "コレッリ", "コレルリ"),
        e("pachelbel", "パッヘルベル", "Pachelbel", "johann pachelbel", "pachelbel", "パッヘルベル"),
        e("telemann", "テレマン", "Telemann", "georg philipp telemann", "telemann", "テレマン"),
        e("purcell", "パーセル", "Purcell", "henry purcell", "purcell", "パーセル"),
        e("albinoni", "アルビノーニ", "Albinoni", "tomaso albinoni", "albinoni", "アルビノーニ"),
        e("haydn", "ハイドン", "Haydn", "joseph haydn", "franz joseph haydn", "haydn", "ハイドン"),
        e("mozart", "モーツァルト", "Mozart", "wolfgang amadeus mozart", "w a mozart", "wa mozart", "mozart", "モーツァルト", "モーツアルト"),
        e("beethoven", "ベートーヴェン", "Beethoven", "ludwig van beethoven", "beethoven", "ベートーヴェン", "ベートーベン"),
        e("schubert", "シューベルト", "Schubert", "franz schubert", "schubert", "シューベルト"),
        e("weber", "ウェーバー", "Weber", "carl maria von weber", "ウェーバー"),
        e("rossini", "ロッシーニ", "Rossini", "gioachino rossini", "gioacchino rossini", "rossini", "ロッシーニ"),
        e("berlioz", "ベルリオーズ", "Berlioz", "hector berlioz", "berlioz", "ベルリオーズ"),
        e("mendelssohn", "メンデルスゾーン", "Mendelssohn", "felix mendelssohn", "felix mendelssohn bartholdy", "mendelssohn", "メンデルスゾーン"),
        e("chopin", "ショパン", "Chopin", "frederic chopin", "fryderyk chopin", "chopin", "ショパン"),
        e("schumann", "シューマン", "Schumann", "robert schumann", "schumann", "シューマン"),
        e("liszt", "リスト", "Liszt", "franz liszt", "liszt", "フランツ リスト"),
        e("wagner", "ワーグナー", "Wagner", "richard wagner", "wagner", "ワーグナー", "ヴァーグナー"),
        e("verdi", "ヴェルディ", "Verdi", "giuseppe verdi", "verdi", "ヴェルディ"),
        e("smetana", "スメタナ", "Smetana", "bedrich smetana", "smetana", "スメタナ"),
        e("bruckner", "ブルックナー", "Bruckner", "anton bruckner", "bruckner", "ブルックナー"),
        e("brahms", "ブラームス", "Brahms", "johannes brahms", "brahms", "ブラームス"),
        e("strauss-j2", "ヨハン・シュトラウス 2 世", "Strauss, Johann II", "johann strauss ii", "johann strauss jr", "johann strauss", "ヨハン シュトラウス"),
        e("strauss-r", "リヒャルト・シュトラウス", "Strauss, Richard", "richard strauss", "r strauss", "リヒャルト シュトラウス"),
        e("saint-saens", "サン＝サーンス", "Saint-Saëns", "camille saint saens", "saint saens", "サン サーンス", "サンサーンス"),
        e("bizet", "ビゼー", "Bizet", "georges bizet", "bizet", "ビゼー"),
        e("bruch", "ブルッフ", "Bruch", "max bruch", "bruch", "ブルッフ"),
        e("mussorgsky", "ムソルグスキー", "Mussorgsky", "modest mussorgsky", "mussorgsky", "moussorgsky", "ムソルグスキー"),
        e("tchaikovsky", "チャイコフスキー", "Tchaikovsky", "pyotr ilyich tchaikovsky", "pyotr il yich tchaikovsky", "peter ilyich tchaikovsky",
            "tchaikovsky", "tschaikowsky", "chaikovsky", "チャイコフスキー"),
        e("dvorak", "ドヴォルザーク", "Dvořák", "antonin dvorak", "dvorak", "ドヴォルザーク", "ドヴォルジャーク", "ドボルザーク", "ドボルジャーク"),
        e("janacek", "ヤナーチェク", "Janáček", "leos janacek", "janacek", "ヤナーチェク"),
        e("grieg", "グリーグ", "Grieg", "edvard grieg", "grieg", "グリーグ"),
        e("rimsky-korsakov", "リムスキー＝コルサコフ", "Rimsky-Korsakov", "nikolai rimsky korsakov", "rimsky korsakov", "リムスキー コルサコフ"),
        e("faure", "フォーレ", "Fauré", "gabriel faure", "faure", "フォーレ"),
        e("elgar", "エルガー", "Elgar", "edward elgar", "elgar", "エルガー"),
        e("puccini", "プッチーニ", "Puccini", "giacomo puccini", "puccini", "プッチーニ"),
        e("mahler", "マーラー", "Mahler", "gustav mahler", "mahler", "マーラー"),
        e("debussy", "ドビュッシー", "Debussy", "claude debussy", "debussy", "ドビュッシー"),
        e("satie", "サティ", "Satie", "erik satie", "satie", "サティ"),
        e("sibelius", "シベリウス", "Sibelius", "jean sibelius", "sibelius", "シベリウス"),
        e("nielsen", "ニールセン", "Nielsen", "carl nielsen", "ニールセン"),
        e("rachmaninoff", "ラフマニノフ", "Rachmaninoff", "sergei rachmaninoff", "sergei rachmaninov", "rachmaninoff", "rachmaninov", "ラフマニノフ"),
        e("holst", "ホルスト", "Holst", "gustav holst", "holst", "ホルスト"),
        e("ravel", "ラヴェル", "Ravel", "maurice ravel", "ravel", "ラヴェル"),
        e("respighi", "レスピーギ", "Respighi", "ottorino respighi", "respighi", "レスピーギ"),
        e("bartok", "バルトーク", "Bartók", "bela bartok", "bartok", "バルトーク"),
        e("stravinsky", "ストラヴィンスキー", "Stravinsky", "igor stravinsky", "stravinsky", "ストラヴィンスキー", "ストラビンスキー"),
        e("prokofiev", "プロコフィエフ", "Prokofiev", "sergei prokofiev", "prokofiev", "prokofieff", "プロコフィエフ"),
        e("gershwin", "ガーシュウィン", "Gershwin", "george gershwin", "gershwin", "ガーシュウィン", "ガーシュイン"),
        e("grofe", "グローフェ", "Grofé", "ferde grofe", "grofe", "グローフェ"),
        e("orff", "オルフ", "Orff", "carl orff", "orff", "オルフ"),
        e("shostakovich", "ショスタコーヴィチ", "Shostakovich", "dmitri shostakovich", "shostakovich", "schostakowitsch", "ショスタコーヴィチ", "ショスタコービッチ"),
        e("khachaturian", "ハチャトゥリアン", "Khachaturian", "aram khachaturian", "khachaturian", "ハチャトゥリアン"),
        e("barber", "バーバー", "Barber", "samuel barber", "バーバー"),
        e("copland", "コープランド", "Copland", "aaron copland", "copland", "コープランド"),
        e("britten", "ブリテン", "Britten", "benjamin britten", "britten", "ブリテン"),
        e("bernstein", "バーンスタイン", "Bernstein", "leonard bernstein"),
        e("piazzolla", "ピアソラ", "Piazzolla", "astor piazzolla", "piazzolla", "ピアソラ"),
        e("part", "ペルト", "Pärt", "arvo part", "ペルト"),
        e("takemitsu", "武満徹", "Takemitsu", "toru takemitsu", "takemitsu", "武満徹", "武満 徹"),
        e("tan-dun", "タン・ドゥン", "Tan Dun", "tan dun", "タン ドゥン"),
        e("vaughan-williams", "ヴォーン・ウィリアムズ", "Vaughan Williams", "ralph vaughan williams", "vaughan williams", "ヴォーン ウィリアムズ"),
        e("franck", "フランク", "Franck", "cesar franck", "セザール フランク"),
        e("borodin", "ボロディン", "Borodin", "alexander borodin", "borodin", "ボロディン"),
        e("paganini", "パガニーニ", "Paganini", "niccolo paganini", "paganini", "パガニーニ"),
        e("offenbach", "オッフェンバック", "Offenbach", "jacques offenbach", "offenbach", "オッフェンバック"),
        e("kodaly", "コダーイ", "Kodály", "zoltan kodaly", "kodaly", "コダーイ"),
        e("williams-j", "ジョン・ウィリアムズ", "Williams, John", "john williams", "ジョン ウィリアムズ"),
        // ミュージカルの作詞家と作曲家の 2 人組。タグでは「Lerner / Loewe」のように 2 人を併記する
        e("lerner-loewe", "ラーナー＆ロウ", "Lerner & Loewe", "lerner loewe", "lerner and loewe", "alan jay lerner frederick loewe"),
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

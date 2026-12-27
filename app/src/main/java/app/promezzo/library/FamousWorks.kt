package app.promezzo.library

/**
 * 有名な作品の、作品名からの作曲家の推定。タグにもアルバム名にも作曲家がない作品に使う。
 *
 * 間違った作曲家にするより不明のままのほうがよいので、1 人に決まるときだけ推定する。次のものは一覧に入れない：
 * - 題名だけでは 1 人に決まらない作品（「レクイエム」「アヴェ・マリア」「死の舞踏」）
 * - クラシックではない曲にもある題名（「亜麻色の髪の乙女」「威風堂々」「Messiah」）。ほかの語と組み合わせて区別できれば入れる
 */
object FamousWorks {

    /**
     * 作曲家の辞書の ID（[ComposerDirectory.Entry.id]）。わからなければ null。
     *
     * @param fromAlbumTitle [title] はアルバム名。名曲集（「白鳥の湖 〜 バレエ名曲集」）をまとめて 1 人の作曲にしないよう、
     *   作品名だけのアルバム名に限る
     */
    fun composerOf(title: String, fromAlbumTitle: Boolean = false): String? {
        val text = Text(title)
        val found = NAMES.filter { (_, names) -> names.any { it.matches(text, whole = fromAlbumTitle) } }.map { it.first } +
            if (fromAlbumTitle) emptyList() else numbered(title)
        return found.distinct().singleOrNull()?.takeIf { it != OTHER }
    }

    /** 照合用の作品名。日本語は語の間の空白の有無が一定でないので、空白を除いた [compact] で探す。 */
    private class Text(title: String) {
        val words = " " + LETTER_AND_DIGIT.replace(TextNorm.fold(title), " ") + " "
        val compact = TextNorm.unifyV(words.replace(" ", ""))
    }

    /**
     * 作品の名前。「&」で区切った語をすべて含めば一致する。「!」で始まる語を含むものは除く。
     * 語は [TextNorm.fold] した形で書く。ラテン文字の語は単語全体（複数形の s も可）、日本語の語は部分文字列で一致させる。
     */
    private class Name(pattern: String) {
        private val parts = pattern.split('&').map { it.trim() }
        private val required = parts.filter { it[0] != '!' }.map { if (isLatin(it)) it else TextNorm.unifyV(it) }
        private val excluded = parts.filter { it[0] == '!' }.map { it.drop(1) }

        fun matches(text: Text, whole: Boolean): Boolean {
            var words = text.words
            var compact = text.compact
            for (part in required) {
                if (isLatin(part)) {
                    val found = listOf(" $part ", " ${part}s ").firstOrNull { it in words } ?: return false
                    words = words.replaceFirst(found, " ")
                } else {
                    if (part !in compact) return false
                    compact = compact.replaceFirst(part, "")
                }
            }
            if (excluded.any { " $it " in text.words }) return false
            // 名前だけのアルバム名か。日本語とラテン文字を組み合わせた名前はないので、どちらかで調べる
            if (whole) return if (isLatin(required[0])) words.trim() in ARTICLES else compact in ALBUM_WORDS
            // ほかの作曲家がその作品をもとに作った曲（「…の主題による変奏曲」「… Fantasy」）は除く
            return DERIVED.none { if (isLatin(it)) " $it " in words else it in compact }
        }

        private fun isLatin(s: String) = s.last() in 'a'..'z' || s.last() in '0'..'9'
    }

    /** 曲種と番号、作品番号、調で区別する作品。番号と作品番号がない作品は null。 */
    private class Numbered(val composer: String, val genre: String, val no: String?, val op: String?, val key: MusicKey)

    /**
     * 曲種（[WorkIdentity.genre]）が同じで、番号、作品番号、調のうち 2 つ以上が同じ作品の作曲家。どれかが食い違う作品は除く。
     * 「Symphony No. 1 in C minor」のように、2 人以上の作品に当てはまるときは、すべての作曲家を返す。
     */
    private fun numbered(title: String): List<String> {
        val key = MusicKey.find(title)
        val ids = WorkIdentity.identifiers(title)
        val op = ids["op"]
        // 「Op. 27 No. 2」の「No. 2」は、曲種の中の番号ではない
        val no = ids["no"]?.takeIf { op?.substringAfter('-', "") != it }
        val numbered = PRELUDE_AND_FUGUE.takeIf { TextNorm.fold(title).let { "prelude and fugue" in it || "前奏曲とフーガ" in it } }
            ?: WorkIdentity.genre(title) ?: return emptyList()
        return NUMBERED.filter { w ->
            val pairs = listOf(w.no to no, w.op to op, w.key to key).filter { (a, b) -> a != null && b != null }
            // 番号や作品番号のない作品には、それが書かれた作品名を一致させない
            w.genre == numbered && !(w.no == null && no != null) && !(w.op == null && op != null) && pairs.size >= 2 && pairs.all { (a, b) -> a == b }
        }.map { it.composer } + listOfNotNull("haydn".takeIf { numbered == "symphony" && op == null && no?.toIntOrNull() in 82..104 })
    }

    private const val PRELUDE_AND_FUGUE = "prelude-and-fugue"

    /** 辞書にない作曲家。同じ番号と調の作品があると、1 人に決められないことを表す */
    private const val OTHER = "?"

    private val LETTER_AND_DIGIT = Regex("(?<=[a-z])(?=[0-9])")
    private val ARTICLES = setOf("", "the", "suite", "the suite")
    private val ALBUM_WORDS = setOf("", "組曲", "全曲", "バレエ", "歌劇")
    private val DERIVED = listOf(
        "fantasy", "paraphrase", "reminiscences", "variations on", "on a theme", "on themes", "based on", "による", "主題", "幻想曲", "パラフレーズ",
    )

    private fun names(composer: String, patterns: String) =
        composer to patterns.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.map(::Name)

    private val NAMES: List<Pair<String, List<Name>>> = listOf(
        names("bach-js", """
            brandenburg concerto; brandenburgische; goldberg variation; well tempered clavier; wohltemperierte; matthew passion; matthaus passion
            john passion; johannes passion; mass in b minor; musical offering; art of fugue; art of the fugue; kunst der fuge; wachet auf
            jesu joy of man; jesus bleibet meine freude; jesu bleibet meine freude; air on a g string; air on the g string; sheep may safely graze
            2 part invention; 3 part invention; two part invention; three part invention; toccata and fugue in d minor; sinfonia to cantata; cantata no
            ブランデンブルク; ブランデンブルグ; ゴルトベルク変奏曲; ゴールドベルク変奏曲; 平均律クラヴィーア; マタイ受難曲; ヨハネ受難曲; ロ短調ミサ; ミサ曲ロ短調
            音楽の捧げもの; フーガの技法; 主よ人の望みの喜び; g線上のアリア; 羊は安らかに草を; 目覚めよと呼ぶ声; トッカータとフーガニ短調; カンタータ第
        """),
        names("handel", """
            water music; royal fireworks; hallelujah chorus; queen of sheba; ombra mai fu; lascia ch io pianga
            水上の音楽; 王宮の花火; ハレルヤコーラス; シバの女王の到着; オンブラマイフ; 私を泣かせてください
        """),
        names("vivaldi", """
            quattro stagioni; concerto & la primavera; concerto & l estate; concerto & l autunno; concerto & l inverno; concerto & four seasons
            l estro armonico; 協奏曲 & 四季; 和声と創意の試み; 調和の霊感
        """),
        names("pachelbel", "canon in d; canon and gigue; kanon in d; カノンとジーグ; カノンニ長調"),
        names("albinoni", "adagio for strings and organ; adagio & g minor & organ; 弦楽とオルガンのためのアダージョ; オルガンと弦楽のためのアダージョ"),
        names("corelli", "fatto per la notte di natale"),
        names("purcell", "dido and aeneas; ディドとエネアス"),
        names("haydn", "symphony & surprise; symphony & farewell; the creation & oratorio; オラトリオ & 天地創造"),
        names("mozart", """
            eine kleine nachtmusik; nozze di figaro; marriage of figaro; don giovanni; magic flute; zauberflote; cosi fan tutte; symphony & jupiter
            symphony & haffner; symphony & linz; アイネクライネ; フィガロの結婚; ドンジョヴァンニ; 魔笛; コジファントゥッテ; 交響曲 & ジュピター
            交響曲 & ハフナー; 交響曲 & リンツ
        """),
        names("beethoven", """
            symphony & eroica; sinfonie & eroica; symphony no 6 & pastoral; symphony no 6 & pastorale; symphonie no 6 & pastorale; symphony no 9 & choral
            sonata & moonlight; sonata & pathetique; sonata & appassionata; sonata & waldstein; hammerklavier; sonata & tempest; sonata & kreutzer
            concerto & emperor; fur elise; egmont; coriolan; fidelio; leonore; trio & archduke; grosse fuge; diabelli variation; eroica variation
            交響曲第3番 & 英雄; 交響曲第5番 & 運命; 交響曲第6番 & 田園; 交響曲第9番 & 合唱; ソナタ & 月光; ソナタ & 悲愴; ソナタ & 熱情; ソナタ & テンペスト
            ソナタ & クロイツェル; ワルトシュタイン; ヴァルトシュタイン; ハンマークラヴィーア; 協奏曲 & 皇帝; エリーゼのために; エグモント; コリオラン
            フィデリオ; レオノーレ; 三重奏曲 & 大公; 大フーガ; ディアベリの主題による; ディアベリ変奏曲
        """),
        names("schubert", """
            symphony & unfinished; trout quintet; quintet & trout; forellenquintett; death and the maiden; tod und das madchen; winterreise; schone mullerin
            wanderer fantasy; 交響曲 & 未完成; 五重奏曲 & ます; 死と乙女; 冬の旅; 美しき水車小屋の娘; さすらい人幻想曲
        """),
        names("weber", "freischutz; invitation to the dance; 魔弾の射手; 舞踏への勧誘"),
        names("rossini", """
            william tell; guillaume tell; barber of seville; barbiere di siviglia; thieving magpie; gazza ladra
            ウィリアムテル; ウイリアムテル; セビリアの理髪師; セヴィリアの理髪師; セビリャの理髪師; 泥棒かささぎ
        """),
        names("berlioz", "symphonie fantastique; harold en italie; harold in italy; roman carnival; 幻想交響曲; イタリアのハロルド; ローマの謝肉祭"),
        names("mendelssohn", """
            midsummer night s dream & overture; hebrides; fingal s cave; symphony & scottish; symphony & italian; symphony & reformation
            songs without words; lieder ohne worte; 夏の夜の夢 & 序曲; フィンガルの洞窟; 交響曲 & スコットランド; 交響曲 & イタリア; 交響曲 & 宗教改革; 無言歌集
        """),
        names("chopin", """
            fantaisie impromptu; minute waltz; etude & revolutionary; polonaise & heroic; polonaise & heroique; prelude & raindrop
            幻想即興曲; 子犬のワルツ; 小犬のワルツ; 革命のエチュード; 練習曲 & 革命; エチュード & 革命; 英雄ポロネーズ; 前奏曲 & 雨だれ; プレリュード & 雨だれ
        """),
        names("schumann", """
            kinderszenen; traumerei; kreisleriana; dichterliebe; symphony & rhenish; 子供の情景; トロイメライ; クライスレリアーナ; 詩人の恋; 交響曲 & ライン
        """),
        names("liszt", "liebestraum; hungarian rhapsody no; hungarian rhapsodies; mephisto waltz; les preludes; ハンガリー狂詩曲; 愛の夢第3番; メフィストワルツ"),
        names("wagner", """
            tristan und isolde; tristan and isolde; tannhauser; lohengrin; meistersinger; gotterdammerung; parsifal; ride of the valkyries; siegfried idyll
            rheingold; fliegende hollander; flying dutchman & overture; トリスタンとイゾルデ; タンホイザー; ローエングリン; マイスタージンガー; 神々の黄昏
            パルジファル; ワルキューレの騎行; ジークフリート牧歌; ラインの黄金; さまよえるオランダ人
        """),
        names("verdi", """
            la traviata; rigoletto; il trovatore; nabucco; forza del destino; 歌劇 & 椿姫; リゴレット; トロヴァトーレ; ナブッコ; 運命の力; 歌劇 & アイーダ
            アイーダ & 凱旋行進曲
        """),
        names("smetana", "ma vlast; moldau; bartered bride; わが祖国; 我が祖国; モルダウ; ヴルタヴァ; 売られた花嫁"),
        names("bruckner", "symphony no 4 & romantic; symphonie no 4 & romantische; 交響曲第4番 & ロマンティック"),
        names("brahms", """
            deutsches requiem; german requiem; academic festival overture; tragic overture; hungarian dance no; ドイツレクイエム; 大学祝典序曲; 悲劇的序曲
            ハンガリー舞曲第
        """),
        names("strauss-j2", """
            blue danube; blauen donau; vienna woods; emperor waltz; kaiserwalzer; kaiser walzer; fledermaus; tritsch tratsch
            青きドナウ; ウィーンの森の物語; 皇帝円舞曲; こうもり & 序曲; トリッチトラッチ
        """),
        names("strauss-r", """
            also sprach zarathustra; till eulenspiegel; ein heldenleben; alpensinfonie; rosenkavalier; four last songs; vier letzte lieder
            ツァラトゥストラ; ティルオイレンシュピーゲル; 英雄の生涯; アルプス交響曲; ばらの騎士; バラの騎士; 4つの最後の歌
        """),
        names("saint-saens", """
            carnival of the animals; carnaval des animaux; danse macabre; samson et dalila; samson and delilah; rondo capriccioso & introduction
            symphony no 3 & organ; 動物の謝肉祭; サムソンとデリラ; 序奏とロンドカプリチオーソ; 交響曲第3番 & オルガン
        """),
        names("bizet", "arlesienne; pearl fishers; pecheurs de perles; carmen & overture; アルルの女; 歌劇 & カルメン; カルメン & 前奏曲; 真珠採り"),
        names("mussorgsky", "pictures at an exhibition; bald mountain; bare mountain; 展覧会の絵; はげ山の一夜; 禿山の一夜"),
        names("tchaikovsky", """
            nutcracker; swan lake; sleeping beauty & waltz; sleeping beauty & ballet; 1812 overture; overture 1812; capriccio italien; symphony & pathetique
            eugene onegin; rococo theme; rococo variation; くるみ割り人形; 白鳥の湖; 眠れる森の美女 & ワルツ; 眠れる森の美女 & バレエ; 大序曲1812年; 序曲1812年
            イタリア奇想曲; 交響曲 & 悲愴; エフゲニーオネーギン; ロココの主題による; ロココ風の主題による
        """),
        names("dvorak", """
            symphony & new world; slavonic dance; quartet & american; rusalka; 交響曲 & 新世界; スラヴ舞曲; スラブ舞曲; 四重奏曲 & アメリカ; ルサルカ
        """),
        names("grieg", "peer gynt; holberg suite; from holberg s time; ペールギュント; ホルベルク組曲; ホルベアの時代"),
        names("rimsky-korsakov", """
            scheherazade & op 35; scheherazade & symphonic suite; flight of the bumblebee; capriccio espagnol
            交響組曲 & シェエラザード; 交響組曲 & シェヘラザード; 熊蜂の飛行; くまんばちの飛行; スペイン奇想曲
        """),
        names("faure", "apres un reve"),
        names("elgar", "enigma variation; pomp and circumstance; salut d amour; エニグマ変奏曲; 威風堂々第1番; 行進曲 & 威風堂々"),
        names("puccini", """
            madama butterfly; madame butterfly; turandot; nessun dorma; gianni schicchi; o mio babbino caro; 歌劇 & 蝶々夫人; トゥーランドット
            誰も寝てはならぬ; ジャンニスキッキ; 歌劇 & トスカ; 歌劇 & ラボエーム
        """),
        names("mahler", """
            symphony of a thousand; lied von der erde; kindertotenlieder; symphony & titan; symphony no 2 & resurrection
            千人の交響曲; 大地の歌; 亡き子をしのぶ歌; 交響曲 & 巨人; 交響曲第2番 & 復活
        """),
        names("debussy", """
            apres midi d un faune; suite bergamasque; children s corner; fille aux cheveux de lin; cathedrale engloutie; golliwog s cakewalk
            牧神の午後; ベルガマスク組曲; 子供の領分; 沈める寺; ゴリウォーグ
        """),
        names("satie", "gymnopedie; gnossienne; je te veux; ジムノペディ; グノシェンヌ; グノシエンヌ; ジュトゥヴ"),
        names("sibelius", "finlandia; valse triste; karelia suite; swan of tuonela; フィンランディア; 悲しきワルツ; カレリア組曲; トゥオネラの白鳥"),
        names("rachmaninoff", """
            rhapsody on a theme of paganini; vocalise & op 34; パガニーニの主題による狂詩曲; パガニーニの主題によるラプソディ
        """),
        names("holst", """
            the planets; bringer of war; bringer of jollity; bringer of peace
            st paul s suite; 組曲 & 惑星; 戦争をもたらす; 快楽をもたらす; 歓喜をもたらす; セントポール組曲
        """),
        names("ravel", """
            daphnis et chloe; pavane pour une infante defunte; gaspard de la nuit; tombeau de couperin; ma mere l oye; tzigane; alborada del gracioso
            ダフニスとクロエ; 亡き王女のためのパヴァーヌ; 夜のガスパール; クープランの墓; マメールロワ; ツィガーヌ; 道化師の朝の歌
        """),
        names("respighi", """
            pines of rome; pini di roma; fountains of rome; fontane di roma; roman festivals; feste romane; ancient airs and dances
            ローマの松; ローマの噴水; ローマの祭; リュートのための古風な
        """),
        names("bartok", """
            strings percussion and celesta; mikrokosmos; romanian folk dances; bluebeard s castle
            弦楽器打楽器とチェレスタ; ミクロコスモス; ルーマニア民俗舞曲; ルーマニア民族舞曲; 青ひげ公の城
        """),
        names("stravinsky", """
            rite of spring; sacre du printemps; firebird & suite; firebird & ballet; petrushka; petrouchka; pulcinella
            春の祭典; 火の鳥 & 組曲; 火の鳥 & バレエ; ペトルーシュカ; プルチネルラ
        """),
        names("prokofiev", """
            peter and the wolf; symphony & classical; lieutenant kije; alexander nevsky; love for three oranges
            ピーターと狼; ピーターとおおかみ; 古典交響曲; 交響曲第1番 & 古典; キージェ中尉; アレクサンドルネフスキー; 3つのオレンジへの恋; 三つのオレンジへの恋
        """),
        names("gershwin", "rhapsody in blue; american in paris; porgy and bess; ラプソディインブルー; パリのアメリカ人; ポーギーとベス"),
        names("grofe", "grand canyon suite; 組曲 & グランドキャニオン"),
        names("orff", "carmina burana; カルミナブラーナ"),
        names("shostakovich", "symphony & leningrad; jazz suite no; 交響曲 & レニングラード; ジャズ組曲第"),
        names("khachaturian", "sabre dance; gayane; masquerade & suite; 剣の舞; ガイーヌ; 仮面舞踏会 & 組曲"),
        names("barber", "adagio for strings & !organ; 弦楽のためのアダージョ"),
        names("copland", "appalachian spring; fanfare for the common man; アパラチアの春; 市民のためのファンファーレ"),
        names("britten", "young person s guide; war requiem; peter grimes; simple symphony; 青少年のための管弦楽入門; 戦争レクイエム"),
        names("bernstein", "candide & overture; キャンディード & 序曲"),
        names("piazzolla", "libertango; adios nonino; リベルタンゴ; アディオスノニーノ"),
        names("part", "spiegel im spiegel; cantus in memoriam; 鏡の中の鏡"),
        names("takemitsu", "november steps; ノヴェンバーステップス"),
        names("vaughan-williams", """
            lark ascending; fantasia on greensleeves; theme by thomas tallis; theme of thomas tallis
            揚げひばり; グリーンスリーヴスによる幻想曲; トマスタリスの主題による幻想曲
        """),
        names("franck", "panis angelicus; 天使の糧"),
        names("borodin", """
            polovtsian dance; polovetsian dance; steppes of central asia; ダッタン人の踊り; だったん人の踊り; 韃靼人の踊り; 中央アジアの草原
        """),
        names("paganini", "24 caprices; 24のカプリース; 24の奇想曲"),
        names("offenbach", "orpheus in the underworld; orphee aux enfers; tales of hoffmann; contes d hoffmann; 天国と地獄 & 序曲; ホフマンの舟歌; ホフマン物語"),
        names("kodaly", "hary janos; ハーリヤーノシュ"),
    )

    /**
     * 「作曲家 番号/作品番号/調」の並び。番号や作品番号がなければ「-」。調は [MusicKey.parse] の形。
     * 作曲家の「?」は [OTHER]。番号と調が同じ別の作曲家の作品（「Symphony No. 9 in D minor」のベートーヴェンとブルックナーなど）は、
     * 作品番号がなければ 1 人に決めない。
     */
    private fun numbered(genre: String, works: String) = works.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { line ->
        val composer = line.substringBefore(' ')
        line.substringAfter(' ').split(' ').map { work ->
            val (no, op, key) = work.split('/')
            Numbered(composer, genre, no.takeIf { it != "-" }, op.takeIf { it != "-" }, MusicKey.parse(key))
        }
    }

    private val NUMBERED: List<Numbered> =
        numbered("symphony", """
            haydn 1/-/D 2/-/C 3/-/G 4/-/D 5/-/A 6/-/D 7/-/C 8/-/G 9/-/C 44/-/e 45/-/f# 49/-/f
            mozart 25/-/g 29/-/A 35/-/D 36/-/C 38/-/D 39/-/Eb 40/-/g
            beethoven 1/21/C 2/36/D 3/55/Eb 4/60/Bb 5/67/c 6/68/F 7/92/A 8/93/F 9/125/d
            schubert 1/-/D 2/-/Bb 3/-/D 4/-/c 5/-/Bb 6/-/C 8/-/b 9/-/C
            mendelssohn 1/11/c 3/56/a 4/90/A 5/107/d
            schumann 1/38/Bb 2/61/C 3/97/Eb 4/120/d
            bruckner 1/-/c 2/-/c 3/-/d 4/-/Eb 5/-/Bb 6/-/A 7/-/E 8/-/c 9/-/d
            brahms 1/68/c 2/73/D 3/90/F 4/98/e
            saint-saens 3/78/c
            tchaikovsky 1/13/g 2/17/c 3/29/D 4/36/f 5/64/e 6/74/b
            dvorak 5/76/F 6/60/D 7/70/d 8/88/G 9/95/e
            borodin 1/-/Eb 2/5/b
            mahler 1/-/D 2/-/c 3/-/d 4/-/G 5/-/c# 6/-/a 7/-/e 8/-/Eb 9/-/D
            elgar 1/55/Ab 2/63/Eb
            sibelius 1/39/e 2/43/D 3/52/C 4/63/a 5/82/Eb 6/104/d 7/105/C
            rachmaninoff 1/13/d 2/27/e 3/44/a
            prokofiev 1/25/D 2/40/d 3/44/c 5/100/Bb 6/111/eb 7/131/c#
            shostakovich 1/10/f 4/43/c 5/47/d 6/54/b 7/60/C 8/65/c 9/70/Eb 10/93/e 11/103/g 12/112/d 15/141/A
            ? 1/26/E 2/29/c 3/43/c
        """) + numbered("violin-concerto", """
            bach-js 1/-/a 2/-/E
            mozart 1/-/Bb 2/-/D 3/-/G 4/-/D 5/-/A
            beethoven -/61/D
            paganini 1/6/D 2/7/b
            mendelssohn -/64/e
            bruch 1/26/g 2/44/d 3/58/d
            brahms -/77/D
            saint-saens 3/61/b
            tchaikovsky -/35/D
            dvorak -/53/a
            elgar -/61/b
            sibelius -/47/d
            prokofiev 1/19/D 2/63/g
            shostakovich 1/77/a 1/99/a 2/129/c#
            ? 1/14/f# 2/22/d 4/31/d 5/37/a 8/47/a -/35/D -/82/a -/28/a
        """) + numbered("piano-concerto", """
            mozart 9/-/Eb 20/-/d 21/-/C 22/-/Eb 23/-/A 24/-/c 25/-/C 26/-/D 27/-/Bb
            beethoven 1/15/C 2/19/Bb 3/37/c 4/58/G 5/73/Eb
            mendelssohn 1/25/g 2/40/d
            chopin 1/11/e 2/21/f
            schumann -/54/a
            liszt 1/-/Eb 2/-/A
            brahms 1/15/d 2/83/Bb
            saint-saens 2/22/g 4/44/c 5/103/F
            tchaikovsky 1/23/bb 2/44/G
            grieg -/16/a
            rachmaninoff 1/1/f# 2/18/c 3/30/d 4/40/g
            prokofiev 1/10/Db 2/16/g 3/26/C 5/55/G
            shostakovich 1/35/c 2/102/F
            ? 2/23/d 4/70/d -/20/f# -/17/a -/85/a
        """) + numbered("cello-concerto", """
            haydn 1/-/C 2/-/D
            schumann -/129/a
            saint-saens 1/33/a
            dvorak -/104/b
            elgar -/85/e
            shostakovich 1/107/Eb 2/126/g
            ? 9/-/Bb
        """) + numbered("piano-sonata", """
            mozart 8/-/a 10/-/C 11/-/A 12/-/F 14/-/c 16/-/C
            beethoven 1/2-1/f 2/2-2/A 3/2-3/C 4/7/Eb 5/10-1/c 6/10-2/F 7/10-3/D 8/13/c 9/14-1/E 10/14-2/G 11/22/Bb 12/26/Ab 13/27-1/Eb 14/27-2/c# 15/28/D
            beethoven 16/31-1/G 17/31-2/d 18/31-3/Eb 19/49-1/g 20/49-2/G 21/53/C 22/54/F 23/57/f 24/78/F# 25/79/G 26/81a/Eb 27/90/e 28/101/A
            beethoven 29/106/Bb 30/109/E 31/110/Ab 32/111/c
            chopin 2/35/bb 3/58/b
            rachmaninoff 1/28/d 2/36/bb
            prokofiev 6/82/A 7/83/Bb 8/84/Bb
            ? 2/19/g# 3/23/f# 4/30/F# 5/53/F#
        """) + numbered("string-quartet", """
            haydn -/76-2/d -/76-3/C -/64-5/D
            mozart 14/-/G 15/-/d 17/-/Bb 19/-/C
            beethoven 1/18-1/F 2/18-2/G 3/18-3/D 4/18-4/c 5/18-5/A 6/18-6/Bb 7/59-1/F 8/59-2/e 9/59-3/C 10/74/Eb 11/95/f 12/127/Eb 13/130/Bb
            beethoven 14/131/c# 15/132/a 16/135/F
            schubert 13/-/a 14/-/d
            brahms 1/51-1/c 2/51-2/a 3/67/Bb
            tchaikovsky 1/11/D
            dvorak 12/96/F
            borodin 2/-/D
            shostakovich 8/110/c
        """) +
            // バッハの「平均律」。ショスタコーヴィチの「24 の前奏曲とフーガ」と番号と調が同じもの（1、5、9 番など）は、1 人に決まらないので除く
            numbered(PRELUDE_AND_FUGUE, """
                bach-js 2/-/c 3/-/C# 4/-/c# 6/-/d 7/-/Eb 8/-/eb 10/-/e 11/-/F 12/-/f 14/-/f# 15/-/G 16/-/g 18/-/g# 19/-/A 20/-/a 22/-/bb 23/-/B 24/-/b
            """)
}

/** 調。異名同音（嬰ニ短調と変ホ短調）は同じとみなす。 */
data class MusicKey(private val pitch: Int, private val minor: Boolean) {
    companion object {
        /** 「C」「c#」「Bb」の形。小文字で始まれば短調 */
        fun parse(s: String) = MusicKey(pitch(s[0], if ('#' in s) 1 else if (s.drop(1) == "b") -1 else 0), s[0].isLowerCase())

        /** 作品名の中の最初の調（「in C-sharp minor」「in D」「cis-Moll」「嬰ハ短調」）。なければ null。 */
        fun find(title: String): MusicKey? {
            val s = TextNorm.nfkc(title)
            return listOfNotNull(
                ENGLISH.find(s)?.let { m -> m.groups[1]!!.range.first to MusicKey(pitch(m.groupValues[1][0], english(m.groupValues[2])), m.groupValues[3].equals("minor", true)) },
                IMPLIED_MAJOR.find(s)?.let { m -> m.groups[1]!!.range.first to MusicKey(pitch(m.groupValues[1][0], english(m.groupValues[2])), false) },
                GERMAN.find(s)?.let { m -> m.range.first to MusicKey(german(m.groupValues[1].lowercase()), m.groupValues[2].equals("moll", true)) },
                JAPANESE.find(s)?.let { m ->
                    val shift = when (m.groupValues[1]) { "変" -> -1; "嬰" -> 1; else -> 0 }
                    m.range.first to MusicKey(pitch("ABCDEFG"["イロハニホヘト".indexOf(m.groupValues[2])], shift), m.groupValues[3] == "短")
                },
            ).minByOrNull { it.first }?.second
        }

        private fun pitch(letter: Char, shift: Int): Int = (mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11).getValue(letter.uppercaseChar()) + shift).mod(12)

        private fun english(accidental: String): Int = when (accidental.lowercase()) {
            "" -> 0
            "sharp", "#", "♯" -> 1
            else -> -1
        }

        /** ドイツ語の音名。b は変ロ、h はロ。 */
        private fun german(name: String): Int = when {
            name == "b" -> 10
            name == "h" -> 11
            name.endsWith("is") -> pitch(if (name[0] == 'h') 'b' else name[0], 1)
            name.length > 1 -> pitch(name[0], -1)
            else -> pitch(name[0], 0)
        }

        private const val LETTER = "([A-Ga-g])(?:[ -]?(flat|sharp|[#♯♭]|b(?=[ -])))?"
        private val ENGLISH = Regex("(?i)(?<![\\p{L}'])$LETTER[ -]*(major|minor)(?!\\p{L})")

        /** 長調を省略した書き方（「in D」「in B flat」）。普通の文（「In A Dream」）と区別するため、後ろに区切りか作品番号がある場合だけ */
        private val IMPLIED_MAJOR = Regex("\\b[Ii]n ([A-G])(?:[ -]?((?i:flat|sharp)|[#♯♭]|b))?(?=\\s*(?:$|[,;:/(\"「『]|[-–]\\s|(?i:op|k|kv|bwv|rv|hob)\\b))")
        private val GERMAN = Regex("(?i)(?<!\\p{L})([a-h](?:is|es|s)?)[ -]*(dur|moll)(?!\\p{L})")
        private val JAPANESE = Regex("([変嬰]?)([イロハニホヘト])([長短])調")
    }
}

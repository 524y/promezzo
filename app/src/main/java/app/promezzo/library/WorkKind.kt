package app.promezzo.library

/** 作品の曲種。一覧の絞り込みに使う。並び順は画面に出す順。 */
enum class WorkKind {
    SYMPHONY,
    CONCERTO,

    /** 管弦楽曲（交響詩、序曲、組曲、舞曲、バレエなど） */
    ORCHESTRAL,

    /** 器楽曲と室内楽曲 */
    INSTRUMENTAL,

    /** 声楽曲とオペラ */
    VOCAL,

    /** 曲種を判断できない作品と、クラシックではない曲 */
    OTHER,
}

/**
 * 作品名と作曲家から [WorkKind] を推定する。
 *
 * [RULES] を上から順に調べ、最初に当てはまった曲種にする。順番には意味がある（「歌劇「○○」序曲」は声楽ではなく管弦楽、
 * 「ヴァイオリンと管弦楽のための協奏曲」は管弦楽ではなく協奏曲）。編成の違う版がある作品（「展覧会の絵」）は区別できない。
 */
object WorkKinds {

    /** @param albumTitle 作品名が番号だけ（「No. 1 in D」）のときに、代わりに調べる */
    fun classify(segment: WorkSegment, albumTitle: String): WorkKind {
        val composer = segment.composer?.entry?.id
        // クラシックではない曲（「Bohemian Rhapsody」）を分類しないよう、作曲家が辞書になければ、番号か調が書かれた作品だけを調べる
        if (composer == null && WorkIdentity.identifiers(segment.title).isEmpty() && !KEY.containsMatchIn(TextNorm.nfkc(segment.title))) {
            return WorkKind.OTHER
        }
        return classify(segment.title, composer)
            ?: albumTitle.takeIf { NUMBER_ONLY.containsMatchIn(TextNorm.fold(segment.title)) }?.let { classify(it, composer) }
            ?: WorkKind.OTHER
    }

    /** @param composer 作曲家の辞書の ID（[ComposerDirectory.Entry.id]）。辞書になければ null */
    private fun classify(title: String, composer: String?): WorkKind? {
        WorkIdentity.identifiers(title)["bwv"]?.let { bwv ->
            return ofBwv(bwv.takeWhile { it.isDigit() }.toInt())
        }
        val text = IGNORED.replace(TextNorm.fold(title), " ").trim()
        // 日本語は語の間の空白の有無が一定でない（「ピアノ・ソナタ」「ピアノソナタ」）
        val compact = text.replace(" ", "")
        return RULES.firstOrNull { it.matches(text, compact, composer) }?.kind
    }

    /** バッハの作品番号は、曲種ごとに分かれている。 */
    private fun ofBwv(number: Int): WorkKind = when (number) {
        in 1..524 -> WorkKind.VOCAL
        in 1041..1065 -> WorkKind.CONCERTO
        in 1066..1071 -> WorkKind.ORCHESTRAL
        else -> WorkKind.INSTRUMENTAL
    }

    /**
     * 1 つの規則。[composers] が空なら作曲家を問わない。[words] が空なら、[composers] の作品すべてに当てはまる。
     *
     * 語は [TextNorm.fold] した形で書く。ラテン文字の語は単語全体（複数形の s も可）で、「*」で始まる語は単語の末尾でも
     * 一致させる（「*konzert」は「Violinkonzert」に一致する）。日本語の語は部分文字列で、「=」で始まる語は作品名全体で一致させる。
     */
    private class Rule(val kind: WorkKind, val composers: Set<String>, words: List<String>) {
        private val all = words.isEmpty()
        private val latin = words.filter { it.last() in 'a'..'z' }.takeIf { it.isNotEmpty() }?.let { list ->
            Regex(list.joinToString("|", prefix = "(?:", postfix = ")s?(?![a-z])") { if (it[0] == '*') it.drop(1) else "(?<![a-z])$it" })
        }
        private val exact = words.filter { it[0] == '=' }.map { it.drop(1) }
        private val japanese = words.filter { it.last() !in 'a'..'z' && it[0] != '=' }

        fun matches(text: String, compact: String, composer: String?): Boolean =
            (composers.isEmpty() || composer in composers) &&
                (all || latin?.containsMatchIn(text) == true || compact in exact || japanese.any { it in compact })
    }

    private fun rule(kind: WorkKind, vararg words: String) = Rule(kind, emptySet(), words.toList())

    private fun rule(composer: String, kind: WorkKind, vararg words: String) = Rule(kind, setOf(composer), words.toList())

    private val RULES: List<Rule> = listOf(
        // 名前だけでは曲種がわからない作品と、名前の中の語と曲種が違う作品
        rule("bach-js", WorkKind.INSTRUMENTAL, "italian concerto", "goldberg", "イタリア協奏曲", "ゴルトベルク", "ゴールドベルク"),
        rule("bach-js", WorkKind.ORCHESTRAL, "g string", "g線上"),
        rule("handel", WorkKind.ORCHESTRAL, "water music", "queen of sheba", "水上の音楽", "シバの女王"),
        rule("vivaldi", WorkKind.CONCERTO, "four seasons", "quattro stagioni", "四季"),
        rule("albinoni", WorkKind.ORCHESTRAL, "adagio", "アダージョ"),
        rule("mozart", WorkKind.ORCHESTRAL, "nachtmusik", "ナハトムジーク"),
        rule("beethoven", WorkKind.CONCERTO, "emperor", "皇帝"),
        rule("beethoven", WorkKind.ORCHESTRAL, "romance", "ロマンス"),
        rule("beethoven", WorkKind.INSTRUMENTAL, "elise", "エリーゼ"),
        rule("schumann", WorkKind.INSTRUMENTAL, "symphonic etude", "etudes symphonique", "交響的練習曲"),
        rule("liszt", WorkKind.ORCHESTRAL, "les prelude", "レプレリュード"),
        rule("liszt", WorkKind.INSTRUMENTAL, "rhapsody", "rhapsodie", "狂詩曲", "ラプソディ"),
        rule("brahms", WorkKind.ORCHESTRAL, "by haydn", "of haydn", "ハイドンの主題"),
        rule("wagner", WorkKind.ORCHESTRAL, "prelude", "vorspiel", "idyll", "前奏曲", "騎行", "牧歌"),
        rule("bizet", WorkKind.ORCHESTRAL, "prelude", "前奏曲", "arlesienne", "アルルの女"),
        rule("smetana", WorkKind.ORCHESTRAL, "ma vlast", "moldau", "vltava", "わが祖国", "我が祖国", "モルダウ", "ヴルタヴァ"),
        rule("saint-saens", WorkKind.ORCHESTRAL, "carnival of the animal", "carnaval des animaux", "動物の謝肉祭"),
        rule("saint-saens", WorkKind.INSTRUMENTAL, "the swan", "le cygne", "白鳥"),
        rule("mussorgsky", WorkKind.ORCHESTRAL, "pictures at an exhibition", "bald mountain", "展覧会の絵", "はげ山"),
        rule("tchaikovsky", WorkKind.ORCHESTRAL, "nutcracker", "swan lake", "sleeping beauty", "variation", "くるみ割り", "白鳥の湖", "眠れる森", "眠りの森"),
        rule("grieg", WorkKind.ORCHESTRAL, "peer gynt", "ペールギュント"),
        rule("rimsky-korsakov", WorkKind.ORCHESTRAL, "scheherazade", "sheherazade", "シェエラザード", "シェヘラザード"),
        rule("elgar", WorkKind.ORCHESTRAL, "enigma", "pomp and circumstance", "エニグマ", "威風堂々"),
        rule("mahler", WorkKind.SYMPHONY, "lied von der erde", "song of the earth", "大地の歌"),
        rule("debussy", WorkKind.ORCHESTRAL, "la mer", "faune", "nocturne", "images pour orchestre", "=海", "牧神", "=夜想曲"),
        rule("sibelius", WorkKind.ORCHESTRAL, "finlandia", "フィンランディア"),
        rule("holst", WorkKind.ORCHESTRAL, "planet", "惑星"),
        rule("ravel", WorkKind.ORCHESTRAL, "bolero", "daphnis", "la valse", "rapsodie espagnole", "ボレロ", "ダフニス", "ラヴァルス", "スペイン狂詩曲"),
        rule("respighi", WorkKind.ORCHESTRAL, "of rome", "di roma", "ローマの"),
        rule("stravinsky", WorkKind.ORCHESTRAL, "rite of spring", "sacre du printemps", "firebird", "petrushka", "春の祭典", "火の鳥", "ペトルーシュカ"),
        rule("strauss-r", WorkKind.ORCHESTRAL, "zarathustra", "eulenspiegel", "don juan", "heldenleben", "ツァラトゥストラ", "オイレンシュピーゲル", "ドンファン", "英雄の生涯"),
        rule("strauss-j2", WorkKind.ORCHESTRAL, "blue danube", "blauen donau", "青きドナウ"),
        rule("orff", WorkKind.VOCAL, "carmina burana", "カルミナ"),

        // オペラの中の、管弦楽だけの曲。オペラの語より先に調べる
        rule(WorkKind.ORCHESTRAL, "*overture", "ouverture", "intermezzo", "序曲", "間奏曲"),
        rule(WorkKind.INSTRUMENTAL, "song without word", "songs without word", "lieder ohne worte", "無言歌"),

        rule(WorkKind.CONCERTO, "concerto", "concerti", "concertino", "concertante", "*konzert", "*koncert", "協奏曲", "協奏交響曲"),
        rule(
            WorkKind.VOCAL, "requiem", "mass", "missa", "messe", "cantata", "kantate", "passion", "oratorio", "messiah", "stabat mater", "ave maria", "gloria",
            "magnificat", "te deum", "aria", "opera", "song", "lied", "lieder", "vocalise", "レクイエム", "ミサ曲", "ミサソレムニス", "カンタータ", "受難曲",
            "オラトリオ", "メサイア", "スターバト", "アヴェマリア", "マニフィカト", "アリア", "歌劇", "オペラ", "歌曲", "ヴォカリーズ",
        ),
        rule(
            WorkKind.ORCHESTRAL, "symphonic", "tone poem", "tondichtung", "sinfonietta", "ballet", "for string", "交響詩", "交響的", "交響組曲",
            "シンフォニエッタ", "バレエ", "弦楽のための",
        ),
        rule(WorkKind.SYMPHONY, "symphony", "symphonies", "symphonie", "sinfonie", "sinfonia", "synphony", "sym", "交響曲", "シンフォニー"),
        rule(WorkKind.VOCAL, "chorus", "choir", "合唱"),
        rule(WorkKind.ORCHESTRAL, "orchestra", "管弦楽", "オーケストラ"),
        rule(
            WorkKind.INSTRUMENTAL, "sonata", "sonate", "sonatina", "sonatine", "quartet", "quartett", "quatuor", "quintet", "quintett", "sextet", "septet",
            "octet", "trio", "duo", "nocturne", "etude", "prelude", "praeludium", "ballade", "polonaise", "mazurka", "impromptu", "fugue", "fuga",
            "toccata", "partita", "invention", "scherzo", "bagatelle", "variations", "variationen", "barcarolle", "berceuse", "ecossaise",
            "albumblatt", "rondo", "arabesque", "chaconne", "passacaglia", "ricercar", "canon", "kanon", "gigue", "solo", "unaccompanied",
            "cello suite", "piano", "klavier", "organ", "harpsichord", "guitar", "lute", "ソナタ", "ソナチネ", "重奏曲", "三重奏", "四重奏", "五重奏",
            "夜想曲", "ノクターン", "練習曲", "エチュード", "前奏曲", "プレリュード", "バラード", "ポロネーズ", "マズルカ", "即興曲", "フーガ", "トッカータ",
            "パルティータ", "インヴェンション", "スケルツォ", "バガテル", "変奏曲", "舟歌", "子守歌", "子守唄", "ロンド", "アラベスク", "シャコンヌ",
            "パッサカリア", "カノン", "ジーグ", "ジーク", "無伴奏", "チェロ組曲", "ピアノ", "オルガン", "チェンバロ", "ギター", "リュート",
        ),

        // 曲種の書かれていない作品と、小品の多い作曲家の舞曲（ショパンのワルツなど）
        Rule(WorkKind.INSTRUMENTAL, setOf("chopin", "satie", "debussy", "ravel", "faure"), emptyList()),
        Rule(WorkKind.VOCAL, setOf("wagner", "verdi", "puccini", "lerner-loewe"), emptyList()),

        rule(
            WorkKind.INSTRUMENTAL, "fantasia", "fantasy", "fantasie", "fantaisie", "romance", "choral", "chorale", "elegy", "elegie", "tango",
            "幻想曲", "ロマンス", "コラール", "エレジー", "悲歌", "タンゴ",
        ),
        rule(
            WorkKind.ORCHESTRAL, "suite", "waltz", "waltzes", "walzer", "valse", "dance", "danse", "tanz", "tanze", "march", "marches", "marche", "marsch",
            "polka", "rhapsody", "rhapsodie", "serenade", "divertimento", "divertimenti", "組曲", "ワルツ", "円舞曲", "舞曲", "行進曲", "ポルカ", "狂詩曲",
            "ラプソディ", "セレナード", "セレナーデ", "ディヴェルティメント",
        ),
        rule("bizet", WorkKind.ORCHESTRAL, "carmen no"),
        rule("bizet", WorkKind.VOCAL, "carmen", "カルメン"),
    )

    /** 曲種の判断に使わない部分：楽団の名前と、編曲のもとの作品（「… based on Ode to Joy from Symphony No. 9」） */
    private val IGNORED = Regex("(?:symphony|philharmonic) orchestra|\\bbased on .*")

    private val NUMBER_ONLY = Regex("^(?:(?:no|nr) ?\\d|第 ?\\d+ ?番)")

    private val KEY = Regex("(?i)\\b(?:major|minor|dur|moll)\\b|[長短]調")
}

# promezzo の開発メモ

- README.md：利用者向けの説明。英語版の README.en.md は要点だけにする。使い方が変わったら両方を直す
- docs/design.md：設計と、画面・再生・解析・ライブラリの動作。実装を変える前に、該当する節を読む。
- docs/development.md：ビルド、署名、リリース、実機での確認の手順
- docs/history.md：解決した問題の経緯と実機確認の結果。不具合を調べるときと、再生・解析・ゲインの処理を変える前に、該当する項目を読む。

## 開発の進め方

- PR は使わず、`main` に直接 push する。
- 作業用のブランチの名前は `claude/` で始める。`main` に反映すると、Build が成功した後に Actions が自動で削除する（クラウドのセッションからは削除できない）。
- コミットは、ビルドとテストが通る機能単位で行う（例：「リミッター」「プリセット」を別のコミットにする）。
- push 前に `./gradlew testDebugUnitTest assembleRelease` が成功することを確認する。
- 段階ごとに APK を作り、ユーザーが実機で試聴してから次の段階に進む。
- 音声処理のロジックは Android に依存しない Kotlin のクラスにして、JVM の単体テストで検証する。
- ライブラリを更新するときは、安定版（alpha/beta/rc 以外）を使う。
- 開発（コードの変更、ビルド、テスト、コミットと push）はクラウドのセッションで行い、実機での確認は、スマホを USB でつないだ PC で行う。
  Actions の Build が成功したら、実行番号（`promezzo-<番号>`）と確認してほしい内容を書いて依頼する。
- リポジトリは公開なので、個人の環境に関すること（PC やセッションの名前、手持ちの曲数、使っているほかのアプリなど）と
  署名鍵をコミットしない。機種名は、その機種に特有の動作の説明にだけ書く。
- 問題の経緯と実機確認の結果は docs/history.md に書き、このファイルには今後も守る決まりだけを書く。

## ビルドと配布

- クラウドの環境では、セットアップスクリプトが Android SDK を `/opt/android-sdk` にインストールし、`local.properties` に `sdk.dir` を書き込む。
- Maven Central は 403/429 でアクセスを制限することがあるので、`settings.gradle.kts` で Google のミラーを先に参照する。
  429 が出たときは `--max-workers=1` を付けて、間隔をあけて再試行する。
- `main` に push すると、Actions の Build ワークフローがテストと署名した APK のビルドを行う。`main` に反映する前に実機で確認するときは、
  作業用のブランチを push して `gh workflow run build.yml --ref <ブランチ>` を実行する。
- クラウドのセッションからは Artifacts（blob.core.windows.net）をダウンロードできない。ビルドの成否とログは、`gh api` の
  check-runs と jobs/{id}/logs で確認する。
- `v*` のタグを push すると GitHub Releases で公開される。タグは、実機での確認が済み、ユーザーが了承してから付ける。

## 実装の決まりと注意点

Media3 の挙動は 1.11.1 で確認した。Media3 を更新するときと、Media3 の挙動に依存する実装を変えるときは、使うバージョンの aar
（Gradle のキャッシュ）を `javap -c -p` で確認する。

### 音声処理

- 音声処理は 32bit float で、`ProcessingAudioSink` で行う。AudioProcessor は使わない（理由は design.md の「処理の流れ」）。
- 同じ形式の曲が続く限り、AudioSink は曲の境界で flush しない（シーク時は flush される）。
- `ProcessingAudioSink.handleBuffer` は同じバッファで再度呼ばれることがあるので、処理は最初の 1 回だけ行う。
- 曲内の位置は「AudioSink に届くタイムスタンプ − onStreamChanged の offsetUs」で求める。
- UI やメインスレッドから変える値（`DspChain` の enabled と curves、`CurveHold` の unavailable と paused）は @Volatile にし、
  再生スレッドが次のバッファの処理で読む。
- 処理は、聞こえている位置より約 0.5 秒先に進んでいる。かけたゲインの表示と記録には、Player の位置ではなく `DspChain.applied` を使う。
- 元の音量より下げる処理は入れない（最後のリミッターを除く）。
- 負荷は release ビルドで確認する（debug ビルドは ART の最適化が抑えられて遅い）。

### ゲイン曲線を待つ処理

- 曲線がない位置の音は、`ProcessingAudioSink.handleBuffer` が false を返して止める（`CurveHold`）。Player は一時停止中でも先のバッファを
  渡すので、Player を止めるだけでは曲線なしの音が混ざる。
- 手動で曲を変えたときに待つかの判断は、Player への操作の時点で行う（`CurveWaitingPlayer`）。曲の切り替えのイベントは、
  新しい曲の処理が始まった後に届くことがある。
- Media3 は、再生中のまま位置が 10 秒進まないと `StuckPlayerException` を出す。`setStuckPlayingDetectionTimeoutMs` は、
  待つ上限（`CurveHold.LIMIT_MS`、30 秒）より長くする（今は 2 倍）。一時停止中は待つ時間に数えない。
- 待っている間は Player を止め、コントローラーには playWhenReady を true と伝える。画面の表示と動作は isPlaying ではなく playWhenReady で決める。
- MediaSession は getter ではなく onPlayWhenReadyChanged の引数の値を使うので、listener に届けるイベントも合わせる（`PlayWhenReadyFilter`）。
- Player.Listener のメソッドは Kotlin の委譲（by）では転送されない。Media3 の更新でメソッドが増えたら、`PlayWhenReadyFilter` に転送を追加する。
- ExoPlayer は play のときだけ音声フォーカスを取得し（STATE_IDLE では取得しない）、pause では手放さない。フォーカスがないと、イヤホンの切断も
  ほかのアプリの再生も知らされないので、待ち始めるときに取得する。
- 待っている間のイヤホンの切断とフォーカスの喪失は、onPlayWhenReadyChanged に、値が false のまま理由だけが変わって届く。

### 解析、再生キュー、画面

- 解析は曲の先頭からしか進められず、中断すると先頭からやり直しになる。解析の順番と中断の条件は design.md の「事前解析」に従う。
- 解析のデコーダーに float の出力を要求しない（`TrackDecoder`）。解析結果の値や保存形式が変わる変更では、`LoudnessProfileCodec.VERSION` を上げる。
- `PlanCache` は、エネルギーの配列が同じオブジェクトかどうかで比べる。`AnalysisRepository` のキャッシュの数（512）を減らすと効かなくなる。
- 空のキューで再生の操作を受けても STATE_ENDED になる。「最後まで再生した」の判断では、曲があることも確かめる。
- Compose の `produceState` は、key が変わっても前の値が残る。key ごとに作り直す状態は `remember(key)` で持つ。
- ジェスチャーのバーを表示しない設定（motorola edge 60 で確認）では `WindowInsets.navigationBars` が 0 になる。画面の下端の余白は
  `mandatorySystemGestures` と大きいほうを使う。

### 文言と言語

- 画面、通知、車の一覧に出す文言はコードに直接書かず、`values/strings.xml`（英語）と `values-ja/strings.xml`（日本語）の両方に書く。
  ログと例外のメッセージは日本語で直接書く。
- 作品や作曲家の ID を、表示名や並び順から作らない（言語を変えると、開いている画面と再生キューが別のものを指す）。

### Android Auto

- `onGetLibraryRoot` ではライブラリの読み込みを待たない。Media3 は、結果が出るまで相手のスレッドを止める。
- 再生キューの mediaId は MediaStore の ID（数字だけ）のままにし、一覧の項目の ID（`BrowseTree`）と区別する。
- 再生キューの MediaItem に `artworkUri` を設定しない。曲に埋め込まれた画像が使われなくなり、通知とロック画面のアートが変わる。
- Media3 は、許可していないコントローラーの操作を知らせずに無視する。Google アプリ（Gemini）は `isTrusted` が false になるので、再生の操作だけを
  個別に許可する。一覧は許可しない。
- 曲に画像が埋め込まれていないことがある（同じフォルダーに画像ファイルがあるだけの曲）。アルバムアートを使う処理は、`artworkData` がない場合も確認する。
- 車との接続は `playback/CarConnection` で調べる。androidx.car.app の `CarConnection` は使わない（1.8.0 で確認。Android Auto のプロセスが終了すると、
  promezzo も終了させられることがある）。ほかのアプリの ContentProvider に問い合わせるときも、結果をすぐに閉じる。
- Android Auto は、一覧の 20 件を超えた項目を知らせずに表示しないことがある。一覧は必ず `BrowseTree.split` を通す。ページに分けて渡す方法は使えない。
- 一覧 1 つの合計が 256 KB を超えると、Media3 が後ろの項目を知らせずに切り捨てる。一覧の項目には、表示に使う値だけを入れる。

## 作らないと決めた機能

ユーザーと相談して決めた。変えるときはユーザーに確認する。

- リアルタイム AGC と、再生中に音量の上限をかける処理（曲線に切り替わるときに音量が変わる、強奏を削る）
- 「幅」以外のゲインの決め方と、弱音の中の短い強音を今より下げる設定（試聴して決めた。design.md の「短い強音の扱い」）
- シークした先の位置から先に解析する機能（解析結果、ゲイン曲線、待つ判断、グラフが「曲の先頭から続いている」ことを前提にしている）
- 再生キューの並べ替え、一覧の再読み込みボタン
- 処理の強さの段階の追加と、場所の名前（以前の 5 段階は隣との差が小さかったので、「オフ・弱・強」に減らした）
- 一時停止中にアプリを消した後の、メディアボタンでの再生の再開（`MediaButtonReceiver` を追加すると、アプリを消した後や端末の再起動後にも
  システムの再生パネルに表示されるようになる）
- ウィジェット、クイック設定のタイル、作品ごとの「続きから再生」（作ったが、使わないので削除した）

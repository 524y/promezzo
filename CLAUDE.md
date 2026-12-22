# promezzo の開発メモ

設計方針と実装の段階は README.md を参照。

## 開発の進め方

- PR は使わず、`main` に直接 push する。
- コミットは、ビルドとテストが通る機能単位で行う（例：「AGC」「リミッター」「プリセット」を別のコミットにする）。
- push 前に `./gradlew testDebugUnitTest assembleRelease` が成功することを確認する。
- 段階ごとに APK を作り、ユーザーが実機で試聴してから次の段階に進む。
- 音声処理のロジックは Android に依存しない Kotlin のクラスにして、JVM の単体テストで検証する。

## 作業の分担

- 開発（コードの変更、ビルド、テスト、コミットと push）はクラウドの Web のセッションで行う。
- 実機（motorola edge 60、Android 16）は PC に USB でつながっていて、PC 側のローカルセッション
  「USB接続のスマホとadb」が adb で操作できる。ローカル側では Actions の成果物のダウンロード、`adb install -r`、
  logcat、画面の表示の取得ができる。
- push 後に Actions の Build が成功したら、Web のセッションから ListAgents で「USB接続のスマホとadb」を探し、
  SendMessage で実機での確認を依頼する。依頼には実行番号（`promezzo-<番号>`）と確認してほしい内容を書く。
  メッセージが届かない場合や返信が来ない場合は、依頼文をユーザーに渡す。

## ビルド環境

- クラウドセッションは専用の「promezzo」環境で動かす。セットアップスクリプトが Android SDK を
  `/opt/android-sdk` にインストールし、`local.properties` に `sdk.dir` を書き込む。
- Maven Central（repo.maven.apache.org）は GitHub Actions やこの環境からのアクセスを 403/429 で
  制限することがある。そのため `settings.gradle.kts` で Google の Maven Central ミラーを先に参照している。
  429 が出たときは `--max-workers=1` を付けて、間隔をあけて再試行する。
- ライブラリを更新するときは、安定版（alpha/beta/rc 以外）を使う。

## APK の配布

- `main` への push と手動実行（workflow_dispatch）で、GitHub Actions の Build ワークフローが
  テストと release APK のビルドを行い、Artifacts に `promezzo-<実行番号>` としてアップロードする。
- 署名鍵は Actions の Secret（`SIGNING_KEYSTORE_BASE64` など 4 つ、README.md 参照）に登録済み。
  鍵ファイルはリポジトリにコミットしない（リポジトリは公開）。
- このセッションのネットワーク設定では、Artifacts のダウンロード（blob.core.windows.net）はできない。
  ビルドの成否とログは `gh api` の check-runs と jobs/{id}/logs で確認できる。

## 音声処理の技術的な注意点

設計の全体は README.md の「音声処理の設計」を参照。実装を変えるときは、使っている Media3 のバージョンの API で確認すること
（Media3 の挙動は、Gradle のキャッシュにある aar を `javap -c -p` で確認してきた）。

- ハイレゾの解像度を保つため、音声処理は 32bit float で行う。DefaultAudioSink の独自 AudioProcessor は
  float 出力時にハイレゾ音源で使われないので、`ProcessingAudioSink` で処理する（AudioProcessor は使わない）。
- ギャップレス再生では、同じ形式の曲が続く限り AudioSink は曲の境界で flush しない（シーク時は flush される）。
- `ProcessingAudioSink.handleBuffer` は、呼び出し元が同じバッファで再度呼ぶことがあるので、処理は最初の 1 回だけ行う。
- レンダラーが AudioSink に渡すタイムスタンプは「サンプルの時刻 + ストリームのオフセット」（BaseRenderer.readSource で加算）。
  曲内の位置は「タイムスタンプ − onStreamChanged の offsetUs」で求める。
- UI のスレッドから変える設定（A/B、ゲイン曲線、待たない曲）は `DspChain` の @Volatile の値にし、
  再生スレッドが次のバッファの処理で読む。
- 曲の切り替えのイベントは、新しい曲の処理が始まった後に届くことがある。手動で曲を変えたときに曲線を待つかの判断は、
  イベントではなく Player への操作の時点で行う（`CurveWaitingPlayer`）。
- ゲイン曲線がない位置では、`ProcessingAudioSink.handleBuffer` が false を返してバッファを受け取らない（`CurveHold`）。
  Player は一時停止中でも先のバッファを AudioSink に渡すので、Player を止めるだけでは曲線なしで処理した音が混ざる。
- Media3 1.11.1 は、再生中のまま位置が 10 秒進まないと `StuckPlayerException` を出す。曲線を待つ時間（最大 30 秒）より
  長くなるよう、`setStuckPlayingDetectionTimeoutMs` で 60 秒にしている。待つ時間の上限を変えるときは合わせて確認する。
- debuggable なビルド（debug）は ART の最適化が抑えられ、音声処理が遅くなる。負荷は release ビルドで確認する。
- 実機（motorola edge 60）はジェスチャーのバーを表示しない設定で、`WindowInsets.navigationBars` が 0 になる。
  画面の下端の余白は `mandatorySystemGestures` も合わせて決める。

## 解決した問題の記録

以下の記録にあるリアルタイム AGC、リアルタイムの音量上限、`GainResettingPlayer` は 2026-12-22 に削除・改名した
（最後の項目を参照）。

### 事前解析でゲインがかからない（promezzo-9 で報告、promezzo-10 で解消を実機で確認）

ユーザーの報告：リアルタイム AGC ではゲインがかかるが、事前解析のゲイン曲線を使うとゲインがかからない。

promezzo-10 では次の 2 つの対策を入れた。どちらが効いたのかは特定できていない。

1. 解析のデコードで float の出力を要求しないようにした（`TrackDecoder`）。異常な解析結果は失敗として扱い、
   保存形式のバージョンを 2 に上げた。
2. 曲線の長さを 2 秒以上超えた位置ではリアルタイム AGC に戻すようにした（`CurveGain`）。

2026-12-20 に実機（motorola edge 60、Android 16）で確認した結果：

- 再生バーの「曲線の位置」は再生位置とほぼ一致した（例：ボレロ 0:47 / 0:47、ラプソディ・イン・ブルー 0:25 / 0:26）。
- 解析の値は正常（例：弱 -39.9 LUFS、強 -16.7 LUFS）で、`AnalysisRepository` の失敗のログは出ていない。
- ゲインがかかり（例：+18.0 dB、+15.8 → +10.8 dB）、ユーザーも試聴で確認した。

再発したときの確認用の表示（再生バー）：「曲線の位置 m:ss / m:ss」が再生位置と同じように進むか、
「解析 弱 … LUFS ・ 強 … LUFS」で弱い部分が -30 LUFS 前後以下、強い部分が -20〜-10 LUFS 程度か。

### 事前解析が途中からやり直しになる（2026-12-20 に実機で発見、promezzo-12 で解消を実機で確認）

ボレロ（15:07）の再生中に、解析の途中の曲線の長さが 8:45 から 3:15 に縮んだ。コードから推定した原因：

- 一覧から曲を選ぶと setMediaItems が呼ばれ、実行中の解析がキャンセルされる（同じアルバムの曲を選び直しても）。
- `TrackDecoder` は曲の先頭からしか解析できないので、キャンセルされた曲は先頭からやり直しになる。
- やり直した解析の短い途中結果が、前回の長い途中結果を置き換えていた。

対策：

- 途中結果は前回より長い場合だけ更新する（`PartialResults`）。
- キューが変わったとき、新しい順番で最初に解析する曲がすでに解析中なら中断せずに続け、残りの曲は新しい順番で解析する
  （`AnalysisQueue`、`CurveCoordinator`）。未解析の別の曲を選んだ場合は、その曲を先に解析する。

promezzo-12 の実機確認（ブルックナー 4 番、ベートーヴェン Vn 協奏曲、マーラー 4 番）で、同じ曲の選び直しで曲線が縮まない、
解析済みの前の曲を選んでも次の曲の解析が中断されない、未解析の別の曲を選ぶとその曲が先に解析される、をすべて確認した。

### 充電中のライブラリ解析が再生する曲の解析を待たせる（promezzo-12 の確認中に発見、promezzo-14 で解消を実機で確認）

充電中は `AnalysisWorker` が動き、再生側と同じロック（Mutex）で 1 曲ずつ解析していた。Mutex は待った順に渡すので、
再生側の解析が終わる・中断されるたびに Worker の曲が 1 曲入り、曲を選んでから曲線ができるまで約 10〜32 秒かかった。

対策：解析に優先度（`AnalysisPriority`）を付け、再生キューの曲の解析が待っている間と実行中は、Worker の解析を
デコードの区切りで一時停止する（`PriorityGate`、`TrackDecoder` の checkpoint）。Worker の解析はキャンセルしないので、
終わったら続きから再開する。再開したときに、その曲の解析が再生側で終わっていたら打ち切る。

promezzo-14 の実機確認（USB で充電中）：曲を選んでから再生開始まで約 0.66 秒（以前は曲線ができるまで約 10〜32 秒）。
再生側の解析の間に Worker の曲は入らず、Worker のデコーダーは解放されずに止まり、再生側の解析が終わると続きから再開した。
充電なしに見せる（`dumpsys battery unplug`）と Worker が止まったので、以前の待ち時間の原因が Worker だったことも裏付けられた。

### 手動で曲を切り替えたときの解析の待機など（promezzo-13 で実装、promezzo-13・14 で実機で確認）

ローカルセッションからの依頼で、次を実装した。

- 再生中に手動で曲を切り替えたとき（曲の選択、次の曲、前の曲）も、ゲイン曲線がまだなければ再生を止めて最大 2 秒待つ
  （`PlayGate`、`GainResettingPlayer`）。
- 「次の曲」「前の曲」で移った曲を優先して解析する（`CurveCoordinator` の onMediaItemTransition）。
- 最初の途中結果を曲の 20 秒分で出す（`AnalysisProgress`）。
- 次の曲の頭の 60 秒分を、再生中の曲の頭の解析の後に別のスレッドで解析する（`AnalysisQueue.headTarget`、
  `AnalysisRepository.analyzeHead`）。

実機確認の結果（無音と途切れは AudioTrack のログと MediaSession の状態で判断したもので、耳での確認ではない）：

- 再生中に未解析の曲へ切り替えると、前の曲は約 0.05 秒で止まり、新しい曲は曲線ができてから鳴り始めた（無音は約 0.6 秒）。
- 待っている間の一時停止キー（MEDIA_PAUSE）で再生は始まらない。待っている間に別の曲を選ぶと、後から選んだ曲だけが再生される。
- 自動で次の曲に進むときは、同じ AudioTrack のまま途切れない。
- 次の曲の頭の解析は全体の解析と並行して約 1.3 秒で終わり、「次の曲」で移ると約 0.13 秒で曲線 0:45 以上で再生が始まった。
- 再生中の曲の曲線は、通常の再生中は常に再生位置より先にあった。

### 待っている間、画面の再生／一時停止ボタンで再生を止められない（promezzo-13 の実機確認で発見、promezzo-16 で解消を実機で確認）

曲線ができるのを待っている間は Player が一時停止しているので isPlaying が false になり、画面のボタンは「再生」の表示だった。
押すと `MainViewModel.togglePlayPause` が play() を呼ぶので、待つのをやめずに待ち時間が最初からやり直しになっていた。

対策：待っている間は、コントローラー（画面、通知、ロック画面）に playWhenReady を true と伝える（`PlayGate.reportedPlayWhenReady`、
`GainResettingPlayer.getPlayWhenReady`）。画面のボタンは isPlaying ではなく playWhenReady で表示と動作を決める（`MainViewModel.showsPause`）。

- MediaSession は onPlayWhenReadyChanged の引数の値を PlayerInfo に取り込む（Media3 1.11.1 の
  `MediaSessionImpl$PlayerListener`）。そのため getter だけでなく、listener に届けるイベントも合わせる（`PlayWhenReadyFilter`）。
- Player.Listener のメソッドはすべて Java の default メソッドで、Kotlin の委譲（by）では転送されない
  （生成されたクラスを javap で確認した）。`PlayWhenReadyFilter` は全メソッドを明示的に転送している。
  Media3 を更新して Player.Listener にメソッドが増えたら、転送を追加すること。

promezzo-16 の実機確認：待っている間に画面のボタン・通知の一時停止ボタンのどちらを押しても再生は始まらず、待っている間の
ボタンは「一時停止」の表示だった。通常の操作（再生／一時停止、次の曲、前の曲、シーク、自動で次の曲に進む、アルバムの最後）で
画面と通知の表示は正しく、途切れもなかった。ロック画面は未確認。待っている間、MediaSession の状態は BUFFERING の後に
PLAYING（位置 0）になるが、表示の問題は見られなかった。

### 再生バーのアルバムアートが曲を変えても切り替わらない（promezzo-21 の確認で発見、promezzo-23 で解消を実機で確認）

`AlbumArt` が `produceState(初期値, key)` を使っていた。produceState の状態は key が変わっても前の値が残るので、
「値がなければ読み込む」の判定で読み込みを飛ばし、最初に表示した画像のままになっていた。key ごとに `remember(key)` で
状態を作り直して解消した。promezzo-23 で、アートのある曲・別のアルバム・アートのない曲（空の枠）の切り替えをすべて確認した。

### 解析が終わった後のゲインの再計算が正しくないように聞こえる（2026-12-21 に報告、実機での確認は未実施）

コードの確認で次の 3 つを見つけて修正した。報告された症状の原因がどれかは、実機では特定していない。

- 「目標」以外の決め方は、作品の曲がすべて解析済みになるまで「目標」の仮の曲線を使う。作品の途中の楽章から再生すると、
  前の楽章の解析がキューの最後になり、仮の曲線が長く続いた。同じ作品の曲を先に解析するようにした（`AnalysisQueue.plan` の works）。
- 新しい曲線に 2 秒かけて移る途中で、次の曲の途中結果などにより曲線がもう一度作り直されると、ゲインが一度に新しい値へ飛んだ。
  内容が同じ曲線なら移行を続け、違う曲線ならその時点のゲインから移り始めるようにした（`CurveGain`）。
- 作品に解析に失敗した曲があると、仮の曲線のままになった。失敗した曲を除いて強弱を求め、失敗の時点でも再計算するようにした
  （`GainPlanner.plan` の unavailable、`AnalysisRepository.hasFailed`）。

その後、「目標」の仮の曲線をやめ、作品全体の強弱を「初期値 → 推定 → 確定」の順に置き換える方式にした（README.md の
「ゲインの決め方」、`RangeStage`、`SampledLoudness`）。段階は再生バーの詳細の「事前解析・作品の強弱は推定」などの表示でわかる。
10 秒ごとに 1 秒の解析の所要時間は、logcat の `AnalysisRepository` の「間隔をあけた解析」に出る（実機では未測定）。

### リアルタイム AGC と音量上限の削除（2026-12-22 に実装、実機での確認は未実施）

ユーザーと相談して次のように変えた。

- リアルタイム AGC を削除した。既定の決め方「幅」と計算が違い、曲線に切り替わるときに音量が変わることと、
  先の音がわからず強奏の頭が大きくなりすぎることが理由。曲線がない位置では、できるまで再生を待つ（`CurveHold`）。
- リアルタイムの音量上限と画面の選択を削除した。目標が低い自宅ほど強奏を削っていた。ゲイン曲線の計算には
  「目標 + 10 LU」の上限を残し、元の音量より下げないようにした（`GainPlanner.BOOST_CEILING_LU`）。
- `GainResettingPlayer` を `CurveWaitingPlayer` に改名した。

実機で確認すること：未解析の長い曲で先の位置へシークしたときの待ち時間（30 秒を超えるなら、シーク先からの解析を検討する）、
画面を消した状態で待った後に再生が始まるか、未解析の曲へ自動で進んだときに待ってから曲線つきで始まるか、
待っている間の表示と一時停止。

### ゲインの決め方を「幅」に一本化（2026-12-22 に実装、実機での確認は未実施）

ユーザーと相談して、比較用の「目標」「固定」「比率」「弱音」と再生バーの「決め方」の切り替えを削除した。同時に「幅」を次のように変えた。

- 強い部分が目標より大きい作品では、変換後の上端を強い部分に合わせる。以前は強い部分が 0 dB で止まる一方、弱い部分は
  「目標 − 幅」に合わせていたので、設定より広い幅が残った。元の音量より下げない方針なので、作品全体を下げる方法は採らない。
- 弱い部分の基準を 10% 点から 5% 点に変えた（静かな冒頭も幅に入りやすくするため）。

実機で確認すること：強い部分が目標より大きい作品で弱音が聞こえやすくなり、強音の音量は変わらないか、
ボレロのような静かな冒頭が聞こえるか、録音のノイズやゲインの変化が気にならないか。

## 実機を PC につないで確認する手順

PC で動くセッション（Claude デスクトップアプリ、または `claude remote-control`）で作業する場合：

1. PC に JDK 21、Android SDK、Platform-Tools（`adb`）を用意し、`local.properties` に `sdk.dir` を書く
   （`local.properties` はコミットしない）。
2. スマホの開発者向けオプションで「USB デバッグ」を有効にし、USB でつないで PC を許可する。`adb devices` で確認する。
3. `./gradlew assembleRelease` でビルドし、`adb install -r app/build/outputs/apk/release/app-release.apk` で入れる。
   ローカルのビルドはデバッグ鍵で署名されるので、GitHub Actions の APK（専用の鍵で署名）を入れてある場合は、
   いったんアンインストールが必要（解析結果のキャッシュも消える）。
4. ログは `adb logcat --pid=$(adb shell pidof app.promezzo)` で見る。

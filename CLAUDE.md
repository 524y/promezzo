# promezzo の開発メモ

設計方針と実装の段階は README.md を参照。

## 開発の進め方

- PR は使わず、`main` に直接 push する。
- コミットは、ビルドとテストが通る機能単位で行う（例：「AGC」「リミッター」「プリセット」を別のコミットにする）。
- push 前に `./gradlew testDebugUnitTest assembleRelease` が成功することを確認する。
- 段階ごとに APK を作り、ユーザーが実機で試聴してから次の段階に進む。
- 音声処理のロジックは Android に依存しない Kotlin のクラスにして、JVM の単体テストで検証する。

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
- UI のスレッドから変える設定（プリセット、A/B、ゲイン曲線、リセット要求）は `DspChain` の @Volatile の値にし、
  再生スレッドが次のバッファの処理で読む。
- 曲の切り替えのイベントは、新しい曲の処理が始まった後に届くことがある。手動で曲を変えたときのリセットは、
  イベントではなく Player への操作の時点で行う（`GainResettingPlayer`）。
- debuggable なビルド（debug）は ART の最適化が抑えられ、音声処理が遅くなる。負荷は release ビルドで確認する。

## 未解決の問題

### 事前解析でゲインがかからない（promezzo-9 で報告、promezzo-10 で対策済み・未確認）

ユーザーの報告：リアルタイム AGC ではゲインがかかるが、事前解析のゲイン曲線を使うとゲインがかからない。
エミュレーターが使えない環境だったため、原因は実機で確認できていない。

原因の候補と、promezzo-10 での対策：

1. 解析のデコードで、出力形式（float か 16bit か）を取り違えてラウドネスが異常な値になり、ゲインが常に 0 dB になる。
   → float の出力を要求しないようにした（`TrackDecoder`）。異常な解析結果は失敗として扱う。保存形式のバージョンを 2 に上げた。
2. 再生位置とゲイン曲線の位置がずれ、曲線の範囲外の値でゲインが固定される。
   → 曲線の長さを 2 秒以上超えた位置ではリアルタイム AGC に戻すようにした（`CurveGain`）。

確認用の表示（再生バー）：

- 「曲線の位置 m:ss / m:ss」：再生位置と同じように進めば、位置の対応は正しい。
- 「解析 弱 … LUFS ・ 強 … LUFS」：弱い部分が -30 LUFS 前後以下、強い部分が -20〜-10 LUFS 程度なら解析は正しい。

まだ直っていなければ、実機をつないで次を確認する：

- `adb logcat -s AnalysisRepository`：解析の失敗（例外）が出ていないか。
- 解析で MediaCodec が出力する形式（`codec.outputFormat` の KEY_PCM_ENCODING）と、`LoudnessAnalyzer` の結果の値。
  必要なら `TrackDecoder` と `CurveCoordinator`、`DspChain.setPosition` に一時的にログを入れる。
- 実際の FLAC で `TrackDecoder` を動かす instrumented テスト（androidTest）を作ると、デコーダーの挙動を直接確かめられる。

## 実機を PC につないで確認する手順

PC で動くセッション（Claude デスクトップアプリ、または `claude remote-control`）で作業する場合：

1. PC に JDK 21、Android SDK、Platform-Tools（`adb`）を用意し、`local.properties` に `sdk.dir` を書く
   （`local.properties` はコミットしない）。
2. スマホの開発者向けオプションで「USB デバッグ」を有効にし、USB でつないで PC を許可する。`adb devices` で確認する。
3. `./gradlew assembleRelease` でビルドし、`adb install -r app/build/outputs/apk/release/app-release.apk` で入れる。
   ローカルのビルドはデバッグ鍵で署名されるので、GitHub Actions の APK（専用の鍵で署名）を入れてある場合は、
   いったんアンインストールが必要（解析結果のキャッシュも消える）。
4. ログは `adb logcat --pid=$(adb shell pidof app.promezzo)` で見る。

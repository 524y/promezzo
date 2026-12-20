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

## 段階 2（音声処理）の技術的な注意点

実装時に、使っている Media3 のバージョンの API で確認すること。

- ハイレゾの解像度を保つため、音声処理は 32bit float で行う。Media3 の DefaultAudioSink は既定では
  16bit PCM で処理するので、float 出力の有効化と、float の入力を受け付ける AudioProcessor が必要。
- ギャップレス再生では、同じ形式の曲が続く限り AudioSink は曲の境界で flush しない。
  ゲインの状態を曲をまたいで引き継ぐ設計にする（シーク時は flush される）。
- debuggable なビルド（debug）は ART の最適化が抑えられ、音声処理が遅くなる。負荷は release ビルドで確認する。
- 処理あり/なしの A/B 切替は、プロセッサーの再構成（再生の中断）なしで切り替えられるようにする。

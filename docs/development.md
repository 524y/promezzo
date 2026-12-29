# promezzo の開発手順

設計は [design.md](design.md) を参照。

## ローカルでのビルド

JDK 21 と Android SDK が必要。SDK の場所は、環境変数 `ANDROID_HOME` か、`local.properties` の `sdk.dir` で指定する
（`local.properties` はコミットしない）。

```sh
./gradlew testDebugUnitTest assembleRelease
```

## APK のビルドと署名

`main` に push すると GitHub Actions（Build ワークフロー）がテストと APK のビルドを実行する。
開発中の APK は、実行結果のページの Artifacts から `promezzo-<番号>` をダウンロードし、zip 内の `app-release.apk` をインストールする。

### お試し版

`gh workflow run build.yml --ref <ブランチ>` で手動で実行したビルドは、プレリリース `test` にもアップロードされる（`publish-test` ジョブ）。
スマホのブラウザで次の URL を開くと、GitHub にログインせずに最新のお試し版をダウンロードできる。zip を展開し、中の `promezzo-test-<番号>.apk` をインストールする。
アプリの最初の画面の「⋮」→「お試し版をダウンロード」でも、同じ URL が開く。URL を変えるときは `AppMenu` も変更する。

<https://github.com/524y/promezzo/releases/download/test/promezzo-test.zip>

- zip は実行のたびに上書きされる。APK を直接置くとブラウザが警告を出すことがあるので、zip にしている。ビルドの番号とコミットは、[`test` のページ](https://github.com/524y/promezzo/releases/tag/test)に表示される。
- `main` への push では更新されない。`main` のお試し版が必要なときは、`--ref main` で実行する。
- 公開されるので、誰でもダウンロードできる。
- お試し版より前にビルドした正式版に戻すには、アンインストールが必要（設定と解析結果も消える）。

`main` の Build が成功すると、`claude/` で始まるブランチのうち、内容がすべて `main` に入っているものを自動で削除する
（`delete-merged-branches` ジョブ）。未反映のコミットがあるブランチは残す。

上書きインストールできるよう、APK は Actions の Secret に登録した専用の鍵で署名する。

| Secret | 内容 |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | 鍵ストア（PKCS12）を base64 に変換した文字列 |
| `SIGNING_STORE_PASSWORD` | 鍵ストアのパスワード |
| `SIGNING_KEY_ALIAS` | 鍵のエイリアス |
| `SIGNING_KEY_PASSWORD` | 鍵のパスワード |

Secret が未登録の場合は、ビルドごとに異なる一時的なデバッグ鍵で署名される（上書きインストールはできない）。

## 実機での確認

1. スマホの開発者向けオプションで「USB デバッグ」を有効にし、USB で PC につないで許可する。`adb devices` で確認する。
2. APK をインストールする：`adb install -r <APK のパス>`

   - GitHub Actions の APK：Artifacts の `promezzo-<番号>` をダウンロードする。`main` に反映する前の変更は、作業用のブランチを push し、
     `gh workflow run build.yml --ref <ブランチ>` でビルドする（PC に JDK がなくても、署名した APK を作れる）。
   - ローカルでビルドした APK：`app/build/outputs/apk/release/app-release.apk`。デバッグ鍵で署名されるので、GitHub Actions の APK を
     インストール済みの場合は、先にアンインストールが必要（設定と解析結果も消える）。
   - Android Auto での確認は、下の「Android Auto での確認」を参照。
3. ログを見る：`adb logcat --pid=$(adb shell pidof app.promezzo)`

| logcat のタグ | 内容 |
|---|---|
| `MainViewModel` | 再生中に 10 秒ごと（画面を表示している間だけ）：ゲイン、曲線の有無と位置、作品の強弱の段階、解析の値 |
| `AnalysisRepository` | 解析の失敗、間隔をあけた解析の所要時間 |
| `FailedTrackSkipper` | 再生できなかった曲とエラーの種類 |
| `LibraryBrowser` | Android Auto に渡した一覧の種類と件数 |
| `ArtworkProvider` | アルバムアートの読み込みを拒否したアプリ |
| `PlaybackService` | 音声などの検索で届いた検索語と付加情報、接続したコントローラー |
| `CarConnection` | 車との接続の状態（0 は未接続、2 は Android Auto） |
| `LevelBadge` | アルバムアートへの強さの印の合成 |
| `MainActivity` | 画面に届いた、検索語での再生の依頼 |

### Android Auto での確認

Google Play 以外からインストールしたアプリは、次の設定をするまで車の画面に表示されない。

1. スマホの Android Auto の設定で「バージョン」を押し、表示された情報を 10 回押して、開発者向けの設定を有効にする。
2. 右上のメニューの開発者向けの設定で「提供元不明のアプリ」を有効にする。

PC の Desktop Head Unit（DHU）で、車がなくても確認できる。

1. Android SDK の SDK Manager で「Android Auto Desktop Head Unit Emulator」（`extras;google;auto`）をインストールする。
2. スマホの Android Auto の設定の右上のメニューで「ヘッドユニット サーバーを起動」を選ぶ。
3. `adb forward tcp:5277 tcp:5277` の後、SDK の `extras/google/auto/` の `desktop-head-unit` を起動する。
   DHU の画面は、起動したターミナルで `screenshot <ファイル名>.png` と入力すると保存できる。

DHU で表示されても、車では表示されない可能性があるので、最後に車でも確認する。

## リリースの手順

1. `app/build.gradle.kts` の `versionName` を変更し、リリースノートを `docs/releases/v<バージョン>.md` に書く。
2. `main` に push し、Build ワークフローで作られた APK を実機で確認する。
3. 確認したコミットに `v<バージョン>` のタグを付けて push する（例：`git tag v1.0.0 <コミット>`、`git push origin v1.0.0`）。
   クラウドのセッションからはタグを push できない（HTTP 403）。PC が使えないときは、スマートフォンのブラウザで GitHub の「Draft a new release」を開き、
   タグの名前を入力して `main` に作成し、「Publish release」を押す。タイトルと説明は空でよい。APK と説明は Build ワークフローが追加する。

タグを push すると、Build ワークフローがテストとビルドを行い、署名した APK を GitHub Releases で公開する。
バージョンに `-beta` を含む場合（例：`1.2.0-beta.1`）は、プレリリースとして公開する。`releases/latest` には正式版が表示されたままになる。
タグと `versionName` が一致しない、リリースノートがない、署名鍵が未登録、のどれかに当てはまる場合は、公開せずに失敗する。

`versionCode` は Build ワークフローの実行番号になるので、手で変更しない。

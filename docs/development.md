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
3. ログを見る：`adb logcat --pid=$(adb shell pidof app.promezzo)`

| logcat のタグ | 内容 |
|---|---|
| `MainViewModel` | 再生中に 10 秒ごと（画面を表示している間だけ）：ゲイン、曲線の有無と位置、作品の強弱の段階、解析の値 |
| `AnalysisRepository` | 解析の失敗、間隔をあけた解析の所要時間 |
| `FailedTrackSkipper` | 再生できなかった曲とエラーの種類 |

## リリースの手順

1. `app/build.gradle.kts` の `versionName` を変更し、リリースノートを `docs/releases/v<バージョン>.md` に書く。
2. `main` に push し、Build ワークフローで作られた APK を実機で確認する。
3. 確認したコミットに `v<バージョン>` のタグを付けて push する（例：`git tag v1.0.0 <コミット>`、`git push origin v1.0.0`）。

タグを push すると、Build ワークフローがテストとビルドを行い、署名した APK を GitHub Releases で公開する。
タグと `versionName` が一致しない、リリースノートがない、署名鍵が未登録、のどれかに当てはまる場合は、公開せずに失敗する。

`versionCode` は Build ワークフローの実行番号になるので、手で変更しない。

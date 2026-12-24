# promezzo の開発手順

設計は [design.md](design.md) を参照。

## ローカルでのビルド

JDK 21 と Android SDK（`ANDROID_HOME`）が必要。

```sh
./gradlew testDebugUnitTest assembleRelease
```

## APK のビルドと署名

`main` に push すると GitHub Actions（Build ワークフロー）がテストと APK のビルドを実行する。
実行結果のページの Artifacts から `promezzo-<番号>` をダウンロードし、zip 内の `app-release.apk` をインストールする。

上書きインストールできるよう、APK は Actions の Secret に登録した専用の鍵で署名する。

| Secret | 内容 |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | 鍵ストア（PKCS12）を base64 に変換した文字列 |
| `SIGNING_STORE_PASSWORD` | 鍵ストアのパスワード |
| `SIGNING_KEY_ALIAS` | 鍵のエイリアス |
| `SIGNING_KEY_PASSWORD` | 鍵のパスワード |

Secret が未登録の場合は、ビルドごとに異なる一時的なデバッグ鍵で署名される（上書きインストールはできない）。

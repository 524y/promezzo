# promezzo

外でクラシック音楽を聴くための Android 音楽プレイヤー。

クラシックは音量の幅（ダイナミックレンジ）が広く、屋外では弱音が騒音に埋もれて聞こえなくなる。
promezzo は曲を事前に解析し、弱音をゆっくり持ち上げることで、手で音量を調整しなくても快適に聴けるようにする。

## 設計方針

| 項目 | 方針 |
|---|---|
| 音源 | 端末内の音楽ファイル（FLAC/WAV/ALAC など） |
| 音量の自動調整 | 作品・楽章単位でラウドネスの推移を事前解析し、数秒〜数十秒単位でゲインを変える。未解析の曲はリアルタイム AGC で処理し、最後にリミッターを入れる |
| 強さの切り替え | 手動プリセット（自宅／電車／歩行など） |
| 対応 OS | Android 13（API 33）以上 |
| 技術構成 | Kotlin、Media3 ExoPlayer＋MediaSessionService、Jetpack Compose |

## 実装の段階

1. **土台**（実装済み）：MediaStore からの読み込み、アルバム単位のギャップレス再生、バックグラウンド再生、GitHub Actions での APK ビルド
2. **DSP の中核**：リアルタイム AGC とリミッター、プリセット、処理あり/なしの A/B 切替
3. **事前解析**：バックグラウンドで解析し、作品単位のゲイン曲線をキャッシュする
4. **ライブラリ**：COMPOSER / WORK / MOVEMENT タグの解析と、作曲家 → 作品 → 演奏の画面
5. **仕上げ**：ゲインの可視化、音量上限の保護、ウィジェット

## APK の入手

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

## ローカルでのビルド

JDK 21 と Android SDK（`ANDROID_HOME`）が必要。

```sh
./gradlew testDebugUnitTest assembleRelease
```

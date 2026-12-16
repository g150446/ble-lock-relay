# ble-lock-relay

余ったAndroidスマホをBLE中継機にして、SESAME 6 Pro を外出先から操作する。Hub3は使わない。非公式。
実在する家の鍵を扱う。**便利さより「誤って解錠しない」「秘密情報を漏らさない」を優先する。**

## 全体像

```
操作用スマホ（controller）→ Tailscale → 家のAndroid（relay）→ BLE → SESAME 6 Pro
```

| モジュール | 役割 | 状態 |
|---|---|---|
| `:relay` | 家に置くAndroidアプリ。鍵の保管、BLE操作、命令の受付 | フェーズ1（BLE検証）実装済み |
| `:controller` | 持ち歩くスマホ用アプリ | フェーズ3 |
| `:protocol` | 命令・署名・検証の共通処理。Android非依存の純粋Kotlin | フェーズ2 |

- Kotlin、Jetpack Compose、Gradle Kotlin DSL、version catalog（`gradle/libs.versions.toml`）。
- BLE操作は `LockClient`（`relay/.../lock/LockClient.kt`）、通信は `CommandTransport`（フェーズ2）というinterfaceで分ける。通信は当面Tailscale版だけ。後でMQTTなどに替えられるようにする。
- 認証は `:protocol` で完結させ、Tailscaleの安全性に依存しない。
- repoは public（github.com/g150446/ble-lock-relay、2026-12-16にユーザーの指示で公開）。**push、リリースはユーザーの指示があるまで行わない。** 秘密情報を含むファイルは絶対にcommitしない（`.gitignore` 参照）。
- 不明点は推測で埋めず、SDKのソースを読んで確かめる。実機でしか分からないことは「未検証」と書く。

## 守ること

1. **実機の鍵の登録や設定を変えない。** SDKの `register`、`reset`、`dropKey`、`configureLockPosition`、`autolock`、ファームウェア更新は呼ばない（`setBleTxPower` などの設定系も同様）。
2. **`toggle` は使わない。** `lock` と `unlock` を別々に使う。
3. **解錠を自動で再試行しない。** 結果が不明なら「不明」（`CommandOutcome.Unknown`）と返す。
4. **解錠は初期状態で無効。** relayの画面で利用者が有効にしたときだけ受け付ける（`RelaySettings.unlockEnabled`、送信直前にも再確認している）。
5. **秘密情報をrepo、ログ、例外メッセージ、テストデータに入れない。** 対象: secretKey、共有QRの中身、実物のdeviceUUID、署名用keystore、Tailscaleの実IP。テストには架空の値（`FakeKeys`）だけを使う。
   - アプリはlogcatに書かない。端末内の記録（`EventLogStore`）には列挙名と数値だけを入れる。例外の文言は `safeErrorText` を通す。
   - `SesameKey.toString()` は伏せ字。SDKの `CHDevice` はdata classで `toString` に秘密が出るので、絶対に文字列化しない。
6. **実機への解錠命令を勝手に送らない。** 実機テストはユーザーが行う。

## SDKについて

公式SDK: https://github.com/CANDY-HOUSE/SesameSDK_Android_with_DemoApp （MIT）
**タグ `v3.0.266-968`（コミット `6e45edb`）に固定。** 2026-12-16にソースで確認した内容:

- JitPack `com.github.CANDY-HOUSE:SesameSDK_Android_with_DemoApp:v3.0.266-968` で取得できる（JitPackのビルドはコミット `6e45edb`）。配布AARはreleaseビルド（`BuildConfig.DEBUG = false`）なので、SDKのデバッグログ（通信内容を出す）は出ない。AARのSHA-256は `gradle/verification-metadata.xml` で固定（`9e83e9bf…b419`）。JitPackからはこのモジュール以外を取らない（`settings.gradle.kts` の `exclusiveContent`）。
- SDK自体はクラウドに接続しない。`CHBleHost` と `CHKeyPersistence` はアプリ側で実装する。本アプリでは `NoCloudBleHost`（登録・署名・アップロードはすべて失敗させる、`isNetworkAvailable=false`）と `RefusingKeyPersistence`（鍵は `KeyVault` が保管）。
- SESAME 6 Proは `deviceModel = "sesame_6_pro"`、productType 21、`CHSesame5Device`（interfaceは `CHSesame5`）。
- 登録済みの鍵は `CHDevice` を組み立てて `CHBleManager.restoreDevice()` に渡す。READMEの登録処理は使わない。
- `secretKey`（16進文字列）に `000000` を含む鍵は制限付き（ゲスト鍵）としてサーバー署名が要る。取り込み時に拒否する（バイト境界をまたぐ場合も含む。SDKと同じく文字列で判定）。
- `enableScan` はservice UUID `0xFD81` のScanFilter付き、`SCAN_MODE_LOW_LATENCY` 固定。全バージョンで `ACCESS_FINE_LOCATION` を確認し、Android 12以降は `BLUETOOTH_SCAN` と `BLUETOOTH_CONNECT` も要る。SDKのmanifestは `BLUETOOTH_SCAN` に `neverForLocation` を付けている。
- `connect()` の成功は「接続を開始した」だけ。`deviceStatus` が `Locked` / `Unlocked` / `Moved` になるまで待つ。
- 切断後の自動再接続はない。`ReceivedAdV` を受けたら間隔を空けて `connect()` し直す（`ReconnectBackoff`）。
- `lock` / `unlock` のコールバック成功は「受理された」だけ。状態は `deviceStatus` と `mechStatus` で確かめる（`CommandStateMachine`）。

指示書になかった、ソースから分かったこと:

- `connect()` は、SDKが接続中とみなしている（内部の `connectR` に登録済み）と**コールバックを一度も呼ばずに戻る**。GATTのコールバックが来ないまま止まると抜けられない（BluetoothのOFF/ONで `connectR` が消える）。45秒止まったら `disconnect()` して記録する。
- 命令のコールバックは、切断時に**呼ばれずに捨てられる**（`cmdCallBack.clear()`）。同じ命令が応答待ちのまま次を送ると、送らずに戻ることもある。だから命令ごとに独自のタイムアウト（10秒）を持つ。
- ログイン時、端末と鍵の時刻差が3秒を超えると、SDKが自動で鍵の時計を合わせる（`time` 命令）。公式アプリと同じ動作で、止められない。
- 広告に履歴ありのフラグがあると、ログイン中のSDKが履歴を読み出す。アップロードしない（`shouldUploadHistory=false`）ので鍵の履歴は消さない。
- 電池残量（%）はSDK 3.xではサーバー（`postBatteryData`）が計算する。本アプリは旧SDK（コミット `230049f`）の換算式で目安を出す（`BatteryEstimate`、6 Proでは未検証）。
- `CHBleManager` は自前でBluetoothの状態を監視し、OFFで全切断、ONでスキャンを再開する。
- **共有QRの `sk` は引き換え用トークンで、鍵ではない**（公式Webのコメント「先去服务端换取真正的二维码内容」と、実機で39バイトにならないことで確認、2026-12-16）。本アプリは引き換えAPIを呼ばない。
- SESAME 5系のBLEログインに使うのはdeviceUUIDとsecretKeyだけ。`keyIndex` と `sesame2PublicKey` は `CHSesame5Device` では使われない。secretKeyは鍵本体の共通の秘密で、鍵ごとの失効はできない。

## 鍵の取り込み

**実際に使う経路は手入力（`ManualKeyParser`）。** 公式Web biz.candyhouse.co の「開発者向け」→「デモ」で機器を選ぶと出る「デバイスUUID」と「デバイスシークレットキー」を入力する。権限は `KeyLevel.UNSPECIFIED`、keyIndexとpublicKeyは0で埋める。QRと同じ検証（`decodeKeyBytes`）を通す。

以下はQRの形式（現在の公式QRはトークンなので、この形式のQRは来ない見込み）。

共有QRのURLクエリ `sk` はBase64（空白は `+` に戻す）。SESAME 5以降は39バイト:
productType(1) / secretKey(16) / sesame2PublicKey(4) / keyIndex(2) / deviceUUID(16)。`l` は権限（0オーナー、1マネージャー、2ゲスト）、`n` は名前。
出典: biz.candyhouse.co `src/utils/biz3utils.js` の `parseDeviceKeyFromUrl`。実装は `ShareQrParser`。

- 長さ39以外、productType 21以外、`000000` を含む鍵、ゲスト権限、権限不明は拒否する。`sk` がなければ「暗号化をオフにして作り直してください」と表示する。
- QRの画像や中身は保存しない。鍵はAndroid KeystoreのAES-256-GCM鍵で暗号化し、`noBackupFilesDir` に置く。バックアップと端末間移行は manifest と `data_extraction_rules.xml` で止めている。

## ビルド

```
./gradlew :relay:lint :relay:testDebugUnitTest :relay:assembleDebug
```

- AGP 9.5.3 / Gradle 9.9.4（配布物のSHA-256を固定）/ Kotlin 2.5.0。compileSdk 37.2（最新AndroidXが要求）、targetSdk 36、minSdk 31。
- 依存を足したら `./gradlew --no-configuration-cache --write-verification-metadata sha256 help :relay:assembleDebug :relay:assembleRelease :relay:testDebugUnitTest :relay:lint` で検証データを更新し、差分を確かめる。
- debugビルドだけに、adbから状態取得と施錠をするBroadcastReceiver（`DUMP` 権限で保護、解錠なし）がある。手順は `docs/phase1-device-test.md`。
- フェーズ1はネットワークを使わないので `INTERNET` 権限を持たない。

## 進捗

- フェーズ1（BLE操作の検証）: Jelly Starで取り込み、接続、施錠・解錠まで確認（2026-12-16）。一晩の消灯テストと公式アプリとの併用は未実施。手順と未検証の一覧は `docs/phase1-device-test.md`。
- フェーズ2以降（命令の受付とペアリング、controller、公開準備）は、実機テストの結果を見てから着手する。

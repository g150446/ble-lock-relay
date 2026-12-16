# ble-lock-relay

[日本語](#日本語) | [English](#english)

---

## 日本語

余っているAndroidスマホをBLE中継機にして、スマートロック SESAME を操作するアプリです。Hub3は使いません。

> **非公式・無保証です。** CANDY HOUSE とは関係ありません。実在の家の鍵を扱うため、**必ず物理キーを持ち歩いてください。** 使用によって生じたいかなる損害（締め出し、誤った解錠、盗難など）についても、作者は責任を負いません。

### いまの状態

**フェーズ1（BLE操作の検証）** まで。中継用スマホの画面から、SESAME 6 Pro の状態表示と施錠・解錠ができます。外出先からの操作（Tailscale経由の命令受付と、持ち歩くスマホ用アプリ）はまだありません。

- 動作確認済み: Unihertz Jelly Star（Android 13）＋ SESAME 6 Pro
- 対応OS: Android 12以上
- 対応機種: SESAME 6 Pro のみ

### 大事な注意

- **鍵の秘密は取り消せません。** 取り込むシークレットキーは鍵本体の秘密そのものです。中継用スマホを盗まれた場合、その鍵だけを無効にする方法はなく、SESAMEの再登録が必要になります。中継用スマホには画面ロックをかけ、家の中に置いてください。
- シークレットキーを人に見せたり、スクリーンショットを撮ったりしないでください。
- 解錠は初期状態で無効です。中継アプリの画面で有効にしたときだけ受け付けます。結果が分からない命令を自動で再送することはありません。
- 中継用スマホは常に充電器につないでおくことになります。バッテリーの膨張などに注意してください。

### 使い方

1. ビルドして中継用スマホに入れます: `./gradlew :relay:installDebug`
2. 公式Web（biz.candyhouse.co）の「開発者向け」→「デモ」で機器を選び、「デバイスUUID」と「デバイスシークレットキー」を中継アプリの「UUIDとシークレットキーを入力」に入れます。
   - 公式アプリの共有QRには鍵そのものは入っていないため、QRからは取り込めません。
3. 権限を許可し、電池の最適化の対象から外して、「中継を開始」を押します。

実機での確認手順は [docs/phase1-device-test.md](docs/phase1-device-test.md) にあります。

### 仕組み

- CANDY HOUSE の公式SDK（[SesameSDK_Android_with_DemoApp](https://github.com/CANDY-HOUSE/SesameSDK_Android_with_DemoApp)、MIT）を、タグ `v3.0.266-968` に固定して使っています。
- クラウドには接続しません。フェーズ1のアプリは `INTERNET` 権限を持ちません。
- 鍵は Android Keystore の AES-GCM 鍵で暗号化して端末内に保存し、バックアップや機種変更の移行の対象から外しています。

---

## English

Control a SESAME smart lock from a spare Android phone acting as a BLE relay. No Hub3 required.

> **Unofficial and without warranty.** Not affiliated with CANDY HOUSE. This handles a real door lock: **always carry your physical key.** The authors are not liable for any damage from using it (lockouts, unintended unlocking, theft, or anything else).

### Status

**Phase 1 (BLE control) only.** From the relay phone's own screen you can see the state of a SESAME 6 Pro and lock or unlock it. Remote control (commands over Tailscale and a companion app for your phone) is not there yet.

- Tested on: Unihertz Jelly Star (Android 13) with a SESAME 6 Pro
- Android 12 or later
- SESAME 6 Pro only

### Read this first

- **The key cannot be revoked.** The secret key you import is the lock's own secret. If the relay phone is stolen, there is no way to disable that key alone; the lock has to be registered again. Keep the relay phone screen-locked and indoors.
- Do not show the secret key to anyone or take screenshots of it.
- Unlocking is off by default and only accepted after you turn it on in the relay app. A command whose result is unknown is never retried automatically.
- The relay phone stays on its charger all the time; watch out for battery swelling.

### Usage

1. Build and install on the relay phone: `./gradlew :relay:installDebug`
2. On the official web app (biz.candyhouse.co), open 開発者向け (Developer) → デモ (Demo), pick your lock, and enter the shown device UUID and device secret key in the relay app's manual entry screen.
   - The official share QR does not contain the key itself, so it cannot be imported from a QR.
3. Grant the permissions, exempt the app from battery optimization, and start the relay.

The on-device test procedure (Japanese) is in [docs/phase1-device-test.md](docs/phase1-device-test.md).

### How it works

- Uses the official CANDY HOUSE SDK ([SesameSDK_Android_with_DemoApp](https://github.com/CANDY-HOUSE/SesameSDK_Android_with_DemoApp), MIT), pinned to tag `v3.0.266-968`.
- No cloud connection. The phase 1 app has no `INTERNET` permission.
- The key is encrypted with an Android Keystore AES-GCM key, stored on the device only, and excluded from backup and device transfer.

---

## License

See [LICENSE](LICENSE). The CANDY HOUSE SDK is used under its MIT License (Copyright (c) 2014-2026 CANDY HOUSE).
SESAME and CANDY HOUSE are trademarks of their respective owner.

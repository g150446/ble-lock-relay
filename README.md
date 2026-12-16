# ble-lock-relay

[日本語](#日本語) | [English](#english)

---

## 日本語

余っているAndroidスマホを家に置いてBLE中継機にし、外出先のスマホから Tailscale 経由でスマートロック SESAME を操作します。Hub3 は使いません。

> **非公式・無保証です。** CANDY HOUSE とは関係ありません。実在の家の鍵を扱うため、**必ず物理キーを持ち歩いてください。** 使用によって生じたいかなる損害（締め出し、誤った解錠、盗難など）についても、作者は責任を負いません。

```
操作用スマホ（Lock Controller）→ Tailscale → 家のAndroid（中継機）→ BLE → SESAME 6 Pro
```

| 部分 | 内容 |
|---|---|
| `relay` | 中継機アプリ。鍵を保管し、BLEで鍵を操作し、Tailscale上で命令を受け付ける |
| `controller` | 操作用アプリ「Lock Controller」。状態の確認、施錠、解錠 |
| `protocol` | 署名・検証の共通処理（Android非依存） |
| `devclient` | 開発用のMac/PC向けCLI（状態と施錠のみ、解錠不可） |

### いまの状態

- 動作確認: Unihertz Jelly Star（Android 13、中継機）、motorola razr 50s（Android 16、操作用）、SESAME 6 Pro
- 対応: Android 12以上。鍵は SESAME 6 Pro のみ
- 未確認: 一晩以上の連続動作、外出先のモバイル回線からの操作。詳細は `docs/` の各テスト手順

### 安全のしくみ

- 中継機は Tailscale のアドレスだけで待ち受けます。Wi-Fi やモバイル回線のアドレスでは待ち受けません。
- 命令はすべて、操作用スマホの鍵（Android Keystore、書き出し不可）で署名され、使い捨てのチャレンジ（30秒）で再送を防ぎます。中継機の応答も署名され、操作用スマホが確かめます。Tailscale の安全性だけには頼りません。
- 解錠用の鍵は状態・施錠用と別です。**解錠は中継機の画面で「解錠を受け付ける」を有効にしている間だけ**実行します（初期状態は無効）。
- 結果が分からない命令（送ったが応答がない等）は「不明」と表示し、自動で再送しません。
- 操作用スマホは、中継機の画面からいつでも失効できます。
- ログに鍵やIPアドレスを残しません。鍵の情報はバックアップや機種変更の移行の対象外です。

### 大事な注意

- **鍵の秘密は取り消せません。** 中継機に取り込むシークレットキーは鍵本体の秘密そのものです。中継機を盗まれた場合、その鍵だけを無効にする方法はなく、SESAMEの再登録が必要です。中継機には画面ロックをかけ、家の中に置いてください。
- 操作用アプリは生体認証を求めません。**画面ロックを解除した操作用スマホを持つ人は解錠を送れます**（解錠前に確認ダイアログは出ます）。操作用スマホには必ず画面ロックをかけてください。
- 中継機は常に充電器につなぎます。バッテリーの膨張などに注意してください。

### 使い方

1. ビルドして入れる: 中継機に `./gradlew :relay:installDebug`、操作用スマホに `./gradlew :controller:installDebug`（署名付きの作り方は [docs/release.md](docs/release.md)）
2. 両方のスマホで Tailscale にログインし、同じ tailnet に入れる
3. 中継機に鍵を取り込む: 公式Web（biz.candyhouse.co）の「開発者向け」→「デモ」で機器を選び、「デバイスUUID」と「デバイスシークレットキー」を中継機アプリの「UUIDとシークレットキーを入力」に入れる（公式アプリの共有QRには鍵そのものが入っていないため使えません）
4. 中継機で権限を許可し、電池の最適化の対象から外して、「中継を開始」
5. 中継機で「操作用スマホを登録（ペアリング）」→ 操作用アプリで QR を読み取る
6. 解錠も使う場合だけ、中継機で「解錠を受け付ける」を有効にする

テスト手順: [フェーズ1（BLE）](docs/phase1-device-test.md)、[フェーズ2（命令の受付）](docs/phase2-device-test.md)、[フェーズ3（操作用アプリ）](docs/phase3-device-test.md)

### 仕組み

- CANDY HOUSE の公式SDK（[SesameSDK_Android_with_DemoApp](https://github.com/CANDY-HOUSE/SesameSDK_Android_with_DemoApp)、MIT）をタグ `v3.0.266-968` に固定して使います。クラウドには接続しません。
- 依存ライブラリはすべてチェックサムで固定しています（`gradle/verification-metadata.xml`）。

脆弱性の報告は [SECURITY.md](SECURITY.md) を見てください。

---

## English

Leave a spare Android phone at home as a BLE relay, and control a SESAME smart lock from your own phone over Tailscale. No Hub3 required.

> **Unofficial and without warranty.** Not affiliated with CANDY HOUSE. This handles a real door lock: **always carry your physical key.** The authors are not liable for any damage from using it (lockouts, unintended unlocking, theft, or anything else).

```
your phone (Lock Controller) → Tailscale → Android at home (relay) → BLE → SESAME 6 Pro
```

| Part | What it does |
|---|---|
| `relay` | Relay app: stores the lock's key, drives the lock over BLE, accepts commands on the tailnet |
| `controller` | "Lock Controller" app for your phone: status, lock, unlock |
| `protocol` | Shared signing and verification (no Android dependency) |
| `devclient` | Development CLI for a computer (status and lock only, cannot unlock) |

### Status

- Tested on: Unihertz Jelly Star (Android 13) as the relay, motorola razr 50s (Android 16) as the controller, SESAME 6 Pro
- Android 12 or later; SESAME 6 Pro only
- Not yet verified: running unattended overnight or longer, and use over mobile data away from home. See the test documents in `docs/` (Japanese)

### Security model

- The relay listens only on its Tailscale address, never on Wi-Fi or mobile addresses.
- Every command is signed by a key on the controller phone (Android Keystore, not exportable) over a one-time 30-second challenge, so it cannot be replayed. The relay signs its answers and the controller checks them. Security does not rest on Tailscale alone.
- Unlocking uses a separate key, and **runs only while "accept unlock" is turned on on the relay's screen** (off by default).
- A command whose result is unknown (sent, but no answer) is shown as unknown and never retried automatically.
- Any controller can be revoked from the relay's screen at any time.
- Logs never hold keys or IP addresses. Key material is excluded from backup and device transfer.

### Read this first

- **The lock's secret cannot be revoked.** The secret key you import into the relay is the lock's own secret. If the relay phone is stolen there is no way to disable just that key; the lock has to be registered again. Keep the relay screen-locked and indoors.
- The controller app does not ask for a fingerprint or face. **Anyone holding your unlocked phone can send an unlock** (after a confirmation dialog). Always use a screen lock on that phone.
- The relay phone stays on its charger all the time; watch out for battery swelling.

### Setup

1. Build and install: `./gradlew :relay:installDebug` on the relay phone, `./gradlew :controller:installDebug` on your phone (signed builds: [docs/release.md](docs/release.md), Japanese)
2. Sign both phones in to the same tailnet
3. Import the key into the relay: on the official web app (biz.candyhouse.co), open 開発者向け (Developer) → デモ (Demo), pick your lock, and enter the device UUID and device secret key in the relay's manual entry screen. The official share QR does not contain the key itself, so it cannot be used
4. On the relay, grant the permissions, exempt the app from battery optimization, and start the relay
5. On the relay, start pairing; scan the QR with Lock Controller
6. Only if you want remote unlocking, turn on "accept unlock" on the relay

### How it works

- Uses the official CANDY HOUSE SDK ([SesameSDK_Android_with_DemoApp](https://github.com/CANDY-HOUSE/SesameSDK_Android_with_DemoApp), MIT), pinned to tag `v3.0.266-968`. No cloud connection.
- Every dependency is pinned by checksum (`gradle/verification-metadata.xml`).

To report a vulnerability, see [SECURITY.md](SECURITY.md).

---

## License

See [LICENSE](LICENSE). The CANDY HOUSE SDK is used under its MIT License (Copyright (c) 2014-2026 CANDY HOUSE).
SESAME and CANDY HOUSE are trademarks of their respective owner.

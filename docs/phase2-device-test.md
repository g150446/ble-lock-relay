# フェーズ2 実機テスト手順（命令の受付とペアリング）

relay（Jelly Star）が Tailscale 経由で署名付きの命令を受け付けることを、Mac の開発用クライアント（`:devclient`）で確かめる。
開発用クライアントは **状態取得と施錠だけ** で、解錠はできない（解錠用の鍵を持たずにペアリングし、解錠のコマンドもない）。

## 仕組み（要点）

- relay は Tailscale の VPN ネットワークのアドレス（100.64.0.0/10）だけで待ち受ける。ポート 48620。Wi-Fi や LTE のアドレスでは待ち受けない。
- 経路: `POST /v1/pair`、`/v1/challenge`、`/v1/command`。JSON、4 KiB まで。`Origin` ヘッダー付き（ブラウザ）は拒否。
- 命令ごとに使い捨てのチャレンジ（30秒）を取り、controller の鍵（ECDSA P-256）で署名する。応答は relay の鍵（Android Keystore）で署名され、controller が検証する。
- 鍵は2種類。状態・施錠用と解錠用。解錠は解錠用の鍵の署名がなければ受け付けず、さらに relay の画面で解錠を有効にしている間だけ実行する。
- ペアリングは relay の画面（または debug 版の adb）で開く。5分間・1回限りの秘密を QR で渡す。
- 拒否の理由は relay の記録（`REQUEST_REJECTED` / `PAIRING_REJECTED`）に残る。相手には大まかなエラーだけを返す。記録に IP アドレスや鍵は入らない。

## 準備

1. Mac と Jelly Star の両方で Tailscale にログインし、同じ tailnet に入れる。Jelly Star では Tailscale の VPN を有効にする。
2. `./gradlew :relay:installDebug :devclient:installDist`
3. relay で「中継を開始」。「遠隔操作（Tailscale）」の欄が「待ち受け中: 100.x.y.z:48620」になること。
4. **解錠を無効にしておく**（このテストでは解錠は使わない）。

## 手順

`export ANDROID_SERIAL=<Jelly Star のシリアル>`（ほかの端末に触れないため。開発用クライアントは未設定だと動かない）
`DC=devclient/build/install/devclient/bin/devclient`

| # | 操作 | 期待 |
|---|---|---|
| 1 | Jelly Star で Tailscale を切る | 欄が「Tailscaleに接続していないため、待ち受けていません」。入れ直すと「待ち受け中」に戻る |
| 2 | `$DC pair mac-dev` | `paired: controller xxxxxx …`。relay の一覧に「mac-dev」（解錠用の鍵: なし）。記録に `PAIRED` |
| 3 | `$DC status` | 実物と同じ施錠状態。`[signature ok]` |
| 4 | `$DC probe tamper` / `replay` / `expired` / `unlock` / `browser` | すべて `refused (PASS)`。記録に `REQUEST_REJECTED`（BAD_SIGNATURE、CHALLENGE_MISSING、CHALLENGE_EXPIRED、KEY_NOT_ALLOWED。browser は記録なし） |
| 5 | Mac から relay の LTE/Wi-Fi 側アドレスに `nc -vz <addr> 48620` | つながらない |
| 6 | （利用者が確認してから）ドアを開けた状態で `$DC lock` | サムターンが施錠側に回り、`lock: locked` |
| 7 | relay の一覧で「mac-dev」を失効 → `$DC status` | `refused (HTTP 403 unauthorized)`。記録に `REQUEST_REJECTED REVOKED` |
| 8 | `$DC forget` | Mac の鍵ファイルが消える |

Mac 側の鍵は `~/.config/ble-lock-relay-dev/controller.properties`（権限600、repo の外）に置かれる。

## 実施結果（2026-12-16、Jelly Star / Android 13 + SESAME 6 Pro、Mac から）

| # | 結果 |
|---|---|
| 1 | 未実施（Tailscale を入れた状態で待ち受け開始は確認） |
| 2 | OK。`PAIRED rQtTLd unlock=no` |
| 3 | OK。`lock=UNLOCKED connection=READY battery=100%`、署名確認済み |
| 4 | すべて PASS。記録は BAD_SIGNATURE、CHALLENGE_MISSING、KEY_NOT_ALLOWED、CHALLENGE_EXPIRED（browser は記録なしで forbidden） |
| 5 | OK。`/proc/net/tcp6` で、待ち受けソケットは tun0 の Tailscale アドレスだけに bind（0.0.0.0 なし）。LTE（ccmni1）とテザリング（ap0）では待ち受けていない |
| 6 | OK。Mac から施錠し、サムターンが施錠側に回った。`lock: locked`、記録は REMOTE_COMMAND → COMMAND_SENT LOCK from REMOTE → COMMAND_RESULT confirmed LOCKED |
| 7 | OK。失効後は challenge の段階で 403、記録に `REQUEST_REJECTED REVOKED` |
| 8 | OK |

## 未検証（実機でしか分からないこと）

1. （済）Tailscale の VPN ネットワークを本アプリから `ConnectivityManager` で見られる。Tailscale のアプリ単位の除外で本アプリを除外した場合は未確認（見えなくなるはず）。
2. （済）tun のアドレスに bind したソケットに、tailnet の他ノード（Mac）から届く。
3. 画面消灯・Doze 中も待ち受けが続くか（部分ウェイクロックと前景サービスで保たれる見込み）。
4. Tailscale の再接続でアドレスが変わったときの張り直し。
5. Ktor CIO の Android 上での安定性（長時間の待ち受け）。

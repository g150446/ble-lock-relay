# リリースの手順

リリースはユーザーの指示があるときだけ行う。署名鍵とそのパスワードは repo に入れない。

## 署名鍵を作る（最初の1回、ユーザーが行う）

repo の外に置く。失くすと同じアプリとして更新できなくなるので、パスワードと一緒に安全な場所へバックアップする。

```
mkdir -p ~/keys && chmod 700 ~/keys
keytool -genkeypair -v -keystore ~/keys/ble-lock-relay-release.jks \
  -alias release -keyalg EC -groupname secp256r1 -validity 10000
chmod 600 ~/keys/ble-lock-relay-release.jks
```

repo の直下に `keystore.properties` を作る（`.gitignore` 済み。権限600にする）:

```
storeFile=/Users/<you>/keys/ble-lock-relay-release.jks
storePassword=...
keyAlias=release
keyPassword=...
```

## ビルド

```
./gradlew :relay:assembleRelease :controller:assembleRelease
```

- 出力: `relay/build/outputs/apk/release/relay-release.apk`、`controller/build/outputs/apk/release/controller-release.apk`。
- `keystore.properties` がなければ未署名の APK になる（CI はこちら）。
- release 版には adb 用の Receiver（`DebugCommandReceiver`）が入らない。release 版の中継機は adb からペアリングできないので、開発用クライアント（`:devclient`）は debug 版の中継機でだけ使える。
- R8（縮小）は無効のまま。SESAME SDK の consumer rules で有効にした場合の動作は未検証。

## 公開前の確認

1. `gitleaks git --redact .` で履歴に秘密がないこと。
2. `apksigner verify --print-certs` で署名を確認。
3. `aapt2 dump permissions`（または merged manifest）で権限が想定どおりであること: 中継機は Bluetooth、位置情報、カメラ、前景サービス、ウェイクロック、通知、INTERNET、ACCESS_NETWORK_STATE。操作用アプリは INTERNET と CAMERA だけ。
4. GitHub の Release に APK と SHA-256 を載せる。

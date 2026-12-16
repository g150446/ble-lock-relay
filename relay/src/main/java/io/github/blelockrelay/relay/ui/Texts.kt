package io.github.blelockrelay.relay.ui

import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.ConnectionState
import io.github.blelockrelay.relay.core.KeyLevel
import io.github.blelockrelay.relay.core.LockState
import io.github.blelockrelay.relay.core.NotSentReason
import io.github.blelockrelay.relay.core.QrError
import io.github.blelockrelay.relay.core.UnknownReason

/** Japanese wording for the screen. Phase 4 moves this to resources with an English version. */
object Texts {
    fun connection(state: ConnectionState): String = when (state) {
        ConnectionState.STOPPED -> "停止中"
        ConnectionState.NO_KEY -> "鍵がありません"
        ConnectionState.NO_PERMISSION -> "権限が足りません"
        ConnectionState.BLUETOOTH_OFF -> "Bluetoothがオフです"
        ConnectionState.NO_SIGNAL -> "鍵の電波を待っています"
        ConnectionState.FOUND -> "鍵を検出（接続待ち）"
        ConnectionState.CONNECTING -> "接続中"
        ConnectionState.LOGGING_IN -> "ログイン中"
        ConnectionState.READY -> "接続済み"
        ConnectionState.UNEXPECTED -> "想定外の状態（記録を確認）"
    }

    fun lock(state: LockState): String = when (state) {
        LockState.LOCKED -> "施錠"
        LockState.UNLOCKED -> "解錠"
        LockState.MOVED -> "手で動かされた"
        LockState.UNKNOWN -> "不明"
    }

    fun level(level: KeyLevel): String = when (level) {
        KeyLevel.OWNER -> "オーナー"
        KeyLevel.MANAGER -> "マネージャー"
        KeyLevel.GUEST -> "ゲスト"
        KeyLevel.UNSPECIFIED -> "不明（手入力）"
    }

    fun outcome(outcome: CommandOutcome): String = when (outcome) {
        is CommandOutcome.Confirmed -> "成功: ${lock(outcome.state)}を確認しました"
        is CommandOutcome.Rejected ->
            "失敗: 鍵が命令を受け付けませんでした（コード ${outcome.resultCode ?: "-"}）。現在の状態: ${lock(outcome.lastState)}"
        is CommandOutcome.NotSent -> "送っていません: ${notSent(outcome.reason)}"
        is CommandOutcome.Unknown ->
            "結果不明: ${unknown(outcome.reason)}。自動で再送はしません。実物の状態を確かめてください。"
    }

    private fun notSent(reason: NotSentReason): String = when (reason) {
        NotSentReason.NOT_RUNNING -> "中継が停止しています"
        NotSentReason.NOT_CONNECTED -> "鍵に接続していません"
        NotSentReason.BLUETOOTH_OFF -> "Bluetoothがオフです"
        NotSentReason.NO_PERMISSION -> "Bluetoothか位置情報の権限がありません"
        NotSentReason.BUSY -> "別の命令を処理中です"
        NotSentReason.UNLOCK_DISABLED -> "解錠が無効になっています"
    }

    private fun unknown(reason: UnknownReason): String = when (reason) {
        UnknownReason.NO_RESPONSE -> "鍵から応答がありません"
        UnknownReason.NOT_CONFIRMED -> "鍵は受け付けましたが、10秒以内に目的の状態になりませんでした"
        UnknownReason.DISCONNECTED -> "処理中に接続が切れました"
    }

    fun qrError(error: QrError): String = when (error) {
        QrError.MISSING_SK ->
            "このQRには鍵が入っていません。公式アプリの鍵共有画面で「暗号化」をオフにして、QRを作り直してください。"
        QrError.NOT_A_KEY_QR -> "鍵共有のQRではありません。"
        QrError.UNSUPPORTED_PRODUCT -> "SESAME 6 Pro の鍵ではありません。現在は SESAME 6 Pro だけに対応しています。"
        QrError.RESTRICTED_KEY ->
            "制限付きの鍵です。使うにはCANDY HOUSEのサーバーの署名が必要なため、取り込めません。オーナーかマネージャーの権限で共有してください。"
        QrError.GUEST_LEVEL -> "ゲスト権限の鍵は使えません。オーナーかマネージャーの権限で共有してください。"
        QrError.BAD_LEVEL -> "QRの権限（l）が読み取れません。"
        QrError.BAD_UUID -> "QRの機器IDが正しくありません。"
        QrError.WRONG_LENGTH ->
            "このQRには鍵そのものではなく、公式サーバーで引き換えるためのトークンが入っています。このアプリはサーバーを使わないため取り込めません。「UUIDとシークレットキーを入力」から取り込んでください。"
        QrError.UUID_FORMAT -> "デバイスUUIDは16進数32桁（ハイフンはあってもなくても可）で入力してください。"
        QrError.SECRET_FORMAT -> "シークレットキーは16進数32桁で入力してください。"
        QrError.TOO_LONG, QrError.NOT_A_URL, QrError.DUPLICATE_PARAMETER, QrError.BAD_BASE64 ->
            "鍵共有QRとして読めませんでした（${error.name}）。"
    }
}

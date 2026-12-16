package io.github.blelockrelay.controller

import io.github.blelockrelay.protocol.CommandResponse

object Texts {
    fun lockState(s: String) = when (s) {
        "LOCKED" -> "施錠中"
        "UNLOCKED" -> "解錠中"
        "MOVED" -> "動作中（手で回された可能性）"
        else -> "不明"
    }

    fun connection(s: String) = when (s) {
        "READY" -> "鍵と接続中"
        "STOPPED" -> "中継が停止しています"
        "NO_SIGNAL" -> "鍵の電波が届いていません"
        "FOUND", "CONNECTING", "LOGGING_IN" -> "鍵に接続しています"
        "BLUETOOTH_OFF" -> "中継機のBluetoothがオフです"
        "NO_PERMISSION" -> "中継機の権限が不足しています"
        "NO_KEY" -> "中継機に鍵がありません"
        else -> "不明（$s）"
    }

    private fun notSent(reason: String) = when (reason) {
        "UNLOCK_DISABLED" -> "中継機で解錠が無効になっています。解錠しませんでした。"
        "NOT_CONNECTED" -> "中継機が鍵とつながっていません。送っていません。"
        "BUSY" -> "中継機が別の命令を処理中です。送っていません。"
        "BLUETOOTH_OFF" -> "中継機のBluetoothがオフです。送っていません。"
        "NO_PERMISSION" -> "中継機の権限が不足しています。送っていません。"
        "NOT_RUNNING" -> "中継が停止しています。送っていません。"
        else -> "送っていません（$reason）。"
    }

    private fun unknownNote(isUnlock: Boolean) =
        "ドアの状態を確かめてください。" + if (isUnlock) "自動では再送しません。" else ""

    fun result(r: CallResult, isUnlock: Boolean): String = when (r) {
        is CallResult.Answered -> answered(r.response, isUnlock)
        is CallResult.Refused -> when (r.httpStatus) {
            403 -> "中継機に拒否されました。この端末が失効されている可能性があります。"
            429 -> "失敗が続いたため、しばらく受け付けられません。少し待ってください。"
            else -> "中継機に拒否されました（${r.httpStatus} ${r.code}）。"
        }
        CallResult.NotReached -> "中継機に届きませんでした（送っていません）。両方のTailscaleが接続しているか確かめてください。"
        CallResult.NoAnswer -> "送りましたが、応答がありません。結果は不明です。" + unknownNote(isUnlock)
        CallResult.Untrusted -> "応答の署名が合いません。この結果は信用できません。" + unknownNote(isUnlock)
    }

    private fun answered(resp: CommandResponse, isUnlock: Boolean): String = when (resp.result) {
        "ok" -> "状態を更新しました。"
        "locked" -> "施錠しました（鍵で確認済み）。"
        "unlocked" -> "解錠しました（鍵で確認済み）。"
        "not_sent" -> notSent(resp.reason)
        "rejected" -> "鍵が命令を拒否しました（${resp.reason}）。"
        else -> "結果は不明です（${resp.reason}）。" + unknownNote(isUnlock)
    }
}

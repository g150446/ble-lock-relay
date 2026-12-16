package io.github.blelockrelay.controller

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.blelockrelay.protocol.CommandResponse
import io.github.blelockrelay.protocol.Crypto
import io.github.blelockrelay.protocol.PairingInfo
import io.github.blelockrelay.protocol.RelayEndpoint
import io.github.blelockrelay.protocol.RemoteCommand
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The camera preview shows the relay's one-time pairing secret.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val store = PairingStore(applicationContext)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) { ControllerScreen(store) }
            }
        }
    }
}

private sealed interface Dialog {
    data class Name(val info: PairingInfo) : Dialog
    data class Message(val text: String) : Dialog
    data object ConfirmUnlock : Dialog
    data object ConfirmForget : Dialog
}

@Composable
private fun ControllerScreen(store: PairingStore) {
    val scope = rememberCoroutineScope()
    var pairing by remember { mutableStateOf(store.load()) }
    var scanning by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<CommandResponse?>(null) }
    var statusAt by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun run(command: RemoteCommand) {
        val p = pairing ?: return
        if (busy) return
        busy = true
        if (command != RemoteCommand.STATUS) message = null
        scope.launch {
            val r = RelayClient.send(p, command)
            if (r is CallResult.Answered) {
                status = r.response
                statusAt = System.currentTimeMillis()
            }
            // A quiet status refresh only reports problems.
            if (command != RemoteCommand.STATUS || r !is CallResult.Answered) {
                message = Texts.result(r, isUnlock = command == RemoteCommand.UNLOCK)
            }
            busy = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (pairing != null) run(RemoteCommand.STATUS) }

    if (scanning) {
        QrScannerScreen(
            prompt = "中継機の画面に出したペアリング用QRを枠に入れてください。",
            onDecoded = { text ->
                scanning = false
                val info = PairingInfo.parse(text)
                dialog = when {
                    info == null -> Dialog.Message("ペアリング用のQRではありません。")
                    !HostPolicy.isTailscaleAddress(info.host) -> Dialog.Message("QRの接続先がTailscaleのアドレスではありません。")
                    else -> Dialog.Name(info)
                }
            },
            onCancel = { scanning = false },
        )
        return
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Lock Controller", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("非公式・無保証。物理キーを持ち歩いてください。", style = MaterialTheme.typography.bodySmall)

        val p = pairing
        if (p == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("中継機が登録されていません。")
                    Text("家の中継機で「操作用スマホを登録（ペアリング）」を押し、出てきたQRを読み取ってください。この端末とも中継機ともTailscaleに接続しておきます。")
                    Button(enabled = !busy, onClick = { scanning = true }) { Text("QRを読み取って登録") }
                    if (busy) Text("登録中…")
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val s = status
                    Text(
                        if (s != null) Texts.lockState(s.lockState) else "状態: 未取得",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (s != null) {
                        Text(Texts.connection(s.connection))
                        Text("電池: " + if (s.batteryPercent >= 0) "約${s.batteryPercent}%（目安）" else "不明")
                    }
                    Text("取得: ${statusAt?.let(::formatTime) ?: "-"}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(enabled = !busy, onClick = { run(RemoteCommand.STATUS) }) { Text("状態を更新") }
                }
            }
            Button(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                onClick = { run(RemoteCommand.LOCK) },
            ) { Text("施錠", fontSize = 20.sp) }
            Button(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                onClick = { dialog = Dialog.ConfirmUnlock },
            ) { Text("解錠", fontSize = 20.sp) }
            if (busy) Text("処理中…（最大30秒ほど）")
            message?.let { Text(it, fontWeight = FontWeight.Bold) }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("この端末の名前: ${p.name}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "中継機ID ${Crypto.shortId(p.relayId)} / この端末のID ${Crypto.shortId(p.controllerId)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { dialog = Dialog.ConfirmForget }) { Text("この端末の登録を消す") }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        is Dialog.Message -> AlertDialog(
            onDismissRequest = { dialog = null },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("閉じる") } },
            text = { Text(d.text) },
        )
        is Dialog.Name -> {
            var name by remember(d) { mutableStateOf("スマホ") }
            val valid = RelayEndpoint.sanitizeName(name) != null
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("この端末を登録") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("中継機 ${Crypto.shortId(d.info.relayId)} に登録します。中継機の一覧に出す名前:")
                        OutlinedTextField(value = name, onValueChange = { name = it.take(RelayEndpoint.MAX_NAME_LENGTH) }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(enabled = valid && !busy, onClick = {
                        dialog = null
                        busy = true
                        scope.launch {
                            val result = RelayClient.pair(d.info, RelayEndpoint.sanitizeName(name)!!)
                            busy = false
                            dialog = when (result) {
                                is PairResult.Paired -> {
                                    store.save(result.pairing)
                                    pairing = result.pairing
                                    run(RemoteCommand.STATUS)
                                    Dialog.Message("登録しました。")
                                }
                                is PairResult.Refused -> Dialog.Message("中継機に断られました。QRの期限が切れたか、すでに使われた可能性があります。もう一度QRを出してください。")
                                PairResult.NotReached -> Dialog.Message("中継機に届きません。両方のTailscaleが接続しているか確かめてください。")
                                PairResult.Failed -> Dialog.Message("登録できませんでした（応答を確認できません）。中継機の一覧を確かめ、出ていれば失効させてからやり直してください。")
                            }
                        }
                    }) { Text("登録する") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
            )
        }
        Dialog.ConfirmUnlock -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("解錠しますか？") },
            text = { Text("ドアの鍵が開きます。結果が不明になっても、自動では再送しません。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    run(RemoteCommand.UNLOCK)
                }) { Text("解錠する") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
        Dialog.ConfirmForget -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("この端末の登録を消しますか？") },
            text = { Text("この端末の鍵と登録情報を消します。中継機の一覧からも「失効」させてください。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    ControllerKeys.deleteAll()
                    store.delete()
                    pairing = null
                    status = null
                    statusAt = null
                    message = null
                }) { Text("消す") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
    }
}

private fun formatTime(millis: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))

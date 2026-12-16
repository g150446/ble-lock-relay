package io.github.blelockrelay.relay.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.blelockrelay.protocol.ControllerRecord
import io.github.blelockrelay.protocol.Crypto
import io.github.blelockrelay.protocol.PairingInfo
import io.github.blelockrelay.relay.RelayApp
import io.github.blelockrelay.relay.RelayRuntime
import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.ConnectionState
import io.github.blelockrelay.relay.core.EventEntry
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.core.LockCommand
import io.github.blelockrelay.relay.core.QrParseResult
import io.github.blelockrelay.relay.core.SesameKey
import io.github.blelockrelay.relay.core.ShareQrParser
import io.github.blelockrelay.relay.lock.CommandSource
import io.github.blelockrelay.relay.lock.SesameLockClient
import io.github.blelockrelay.relay.net.TransportState
import io.github.blelockrelay.relay.service.RelayService
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The camera preview shows a key QR, and the pairing screen a one-time secret:
        // keep both out of screenshots and the recents thumbnail.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val runtime = (application as RelayApp).runtime
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    RelayScreen(runtime)
                }
            }
        }
    }
}

private fun runtimePermissions(): Array<String> = buildList {
    addAll(SesameLockClient.REQUIRED_PERMISSIONS)
    // Android asks for both location levels together.
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

private fun missingPermissions(context: Context): List<String> = runtimePermissions().filter {
    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
}

private fun ignoresBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun formatTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))

private sealed interface Dialog {
    data class ImportKey(val key: SesameKey) : Dialog
    data class Message(val text: String) : Dialog
    data object ConfirmUnlock : Dialog
    data object ConfirmEnableUnlock : Dialog
    data object ConfirmDeleteKey : Dialog
    data class ConfirmRevoke(val record: ControllerRecord) : Dialog
}

@Composable
private fun RelayScreen(runtime: RelayRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by runtime.lockClient.snapshot.collectAsStateWithLifecycle()
    val keyInfo by runtime.keyInfo.collectAsStateWithLifecycle()
    val keyUnreadable by runtime.keyUnreadable.collectAsStateWithLifecycle()
    val running by runtime.relayRunning.collectAsStateWithLifecycle()
    val unlockEnabled by runtime.settings.unlockEnabled.collectAsStateWithLifecycle()
    val entries by runtime.events.entries.collectAsStateWithLifecycle()
    val transportState by runtime.transport.state.collectAsStateWithLifecycle()
    val controllers by runtime.controllers.list.collectAsStateWithLifecycle()
    var pairing by remember { mutableStateOf<PairingInfo?>(null) }

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val missing = remember(resumeTick) { missingPermissions(context) }
    // Notifications are optional: the relay runs without them, the notification is just hidden.
    val bleReady = missing.none { it in SesameLockClient.REQUIRED_PERMISSIONS }
    val batteryExempt = remember(resumeTick) { ignoresBatteryOptimizations(context) }

    var scanning by remember { mutableStateOf(false) }
    var entering by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumeTick++
    }

    fun runCommand(command: LockCommand) {
        busy = true
        lastResult = null
        scope.launch {
            val outcome: CommandOutcome = runtime.lockClient.execute(command, CommandSource.SCREEN)
            lastResult = Texts.outcome(outcome)
            busy = false
        }
    }

    if (scanning) {
        QrScannerScreen(
            onDecoded = { text ->
                scanning = false
                dialog = when (val parsed = ShareQrParser.parse(text)) {
                    is QrParseResult.Ok -> Dialog.ImportKey(parsed.key)
                    is QrParseResult.Err -> {
                        runtime.events.record(EventKind.KEY_REJECTED, parsed.error.name)
                        Dialog.Message(Texts.qrError(parsed.error))
                    }
                }
            },
            onCancel = { scanning = false },
        )
        return
    }

    pairing?.let { info ->
        PairingScreen(
            info = info,
            remainingMillis = runtime.endpoint::pairingRemainingMillis,
            onClose = {
                runtime.cancelPairing()
                pairing = null
            },
        )
        return
    }

    if (entering) {
        ManualKeyEntryScreen(
            onParsed = { key ->
                entering = false
                dialog = Dialog.ImportKey(key)
            },
            onRejected = { error -> runtime.events.record(EventKind.KEY_REJECTED, "manual ${error.name}") },
            onCancel = { entering = false },
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.padding(top = 8.dp))
            Text("BLE Lock Relay", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("フェーズ2 検証版（非公式・無保証）。物理キーを手元に置いて使ってください。", style = MaterialTheme.typography.bodySmall)
        }

        item {
            Section("準備") {
                if (missing.isEmpty()) {
                    Text("権限: すべて許可済み")
                } else {
                    Text(if (bleReady) "権限: 通知が未許可です（中継は動きます）" else "権限: Bluetoothか位置情報が未許可です（中継を開始できません）")
                    Button(onClick = { permissionLauncher.launch(runtimePermissions()) }) { Text("権限を許可する") }
                }
                if (batteryExempt) {
                    Text("電池の最適化: 対象外（推奨どおり）")
                } else {
                    Text("電池の最適化: 対象になっています。画面消灯中に止まらないよう、一覧でこのアプリを「最適化しない」にしてください。")
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }) { Text("電池の最適化の設定を開く") }
                }
                Text(
                    "このスマホで公式SESAMEアプリが動いていると、BLE接続が競合します。公式アプリは強制停止してください。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        item {
            Section("鍵") {
                val info = keyInfo
                when {
                    info != null -> {
                        Text("SESAME 6 Pro「${info.name ?: "名前なし"}」  権限: ${Texts.level(info.level)}")
                        OutlinedButton(onClick = { dialog = Dialog.ConfirmDeleteKey }) { Text("この端末から鍵を削除") }
                    }
                    else -> {
                        if (keyUnreadable) Text("保存した鍵を読み出せません。削除して取り込み直してください。")
                        Text("鍵がありません。公式Webの「開発者向け」に出るUUIDとシークレットキーを入力して取り込みます。")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { entering = true }) { Text("UUIDとシークレットキーを入力") }
                            OutlinedButton(onClick = { scanning = true }) { Text("QRを読み取る") }
                            if (keyUnreadable) OutlinedButton(onClick = { dialog = Dialog.ConfirmDeleteKey }) { Text("削除") }
                        }
                    }
                }
            }
        }

        item {
            Section("中継") {
                Text(if (running) "動作中" else "停止中")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !running && keyInfo != null && bleReady,
                        onClick = { RelayService.start(context) },
                    ) { Text("中継を開始") }
                    OutlinedButton(enabled = running, onClick = { RelayService.stop(context) }) { Text("中継を停止") }
                }
            }
        }

        item {
            Section("遠隔操作（Tailscale）") {
                Text(
                    when (val t = transportState) {
                        TransportState.Stopped -> "停止中（中継を開始すると待ち受けます）"
                        TransportState.NoTailnet -> "Tailscaleに接続していないため、待ち受けていません"
                        is TransportState.Listening -> "待ち受け中: ${t.host}:${t.port}"
                        is TransportState.Failed -> "待ち受けを開始できません（${t.reason}）"
                    },
                )
                Text("この中継機のID: ${runtime.relayShortId}", style = MaterialTheme.typography.bodySmall)
                Button(
                    enabled = transportState is TransportState.Listening,
                    onClick = {
                        pairing = runtime.startPairing()
                        if (pairing == null) dialog = Dialog.Message("ペアリングを開始できません。Tailscaleでの待ち受けを確認してください。")
                    },
                ) { Text("操作用スマホを登録（ペアリング）") }
                if (controllers.isEmpty()) {
                    Text("登録済みの操作用スマホはありません。")
                } else {
                    controllers.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.name + if (c.revoked) "（失効済み）" else "")
                                Text(
                                    "ID ${Crypto.shortId(c.id)}  登録 ${formatTime(c.pairedAtEpochMillis)}  解錠用の鍵: ${if (c.unlockKey != null) "あり" else "なし"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (!c.revoked) TextButton(onClick = { dialog = Dialog.ConfirmRevoke(c) }) { Text("失効") }
                        }
                    }
                }
            }
        }

        item {
            Section("状態") {
                Text("接続: ${Texts.connection(snapshot.connection)}")
                Text("施錠状態: ${Texts.lock(snapshot.lockState)}", fontWeight = FontWeight.Bold)
                val battery = snapshot.batteryPercent?.let { p ->
                    "約$p%（目安）" + (snapshot.batteryVoltage?.let { " / %.2fV".format(Locale.ROOT, it) } ?: "")
                } ?: "不明"
                Text("電池: $battery")
                Text("最終更新: ${snapshot.lastUpdatedAtMillis?.let(::formatTime) ?: "なし"}")
            }
        }

        item {
            Section("操作") {
                val ready = snapshot.connection == ConnectionState.READY
                Button(enabled = ready && !busy, onClick = { runCommand(LockCommand.LOCK) }) { Text("施錠") }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("解錠を受け付ける", modifier = Modifier.weight(1f))
                    Switch(
                        checked = unlockEnabled,
                        onCheckedChange = { on ->
                            if (on) dialog = Dialog.ConfirmEnableUnlock else runtime.setUnlockEnabled(false)
                        },
                    )
                }
                Text("初期状態は無効です。無効の間は、この画面からも遠隔操作からも解錠しません。", style = MaterialTheme.typography.bodySmall)
                Button(
                    enabled = ready && !busy && unlockEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { dialog = Dialog.ConfirmUnlock },
                ) { Text("解錠") }
                if (busy) Text("処理中…（最大10秒）")
                lastResult?.let { Text(it, fontWeight = FontWeight.Bold) }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("記録（新しい順、最大${io.github.blelockrelay.relay.storage.EventLogStore.CAPACITY}件）", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { runtime.events.clear() }) { Text("消去") }
            }
        }
        items(entries.asReversed()) { entry -> EventRow(entry) }
        item { Spacer(Modifier.padding(bottom = 24.dp)) }
    }

    when (val d = dialog) {
        null -> Unit
        is Dialog.Message -> AlertDialog(
            onDismissRequest = { dialog = null },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("閉じる") } },
            text = { Text(d.text) },
        )
        is Dialog.ImportKey -> AlertDialog(
            onDismissRequest = { d.key.wipe(); dialog = null },
            title = { Text("鍵を取り込みますか？") },
            text = {
                Text("SESAME 6 Pro「${d.key.name ?: "名前なし"}」\n権限: ${Texts.level(d.key.level)}\n\nこの端末の中に暗号化して保存します。入力した値やQRの内容は、ほかには保存しません。")
            },
            confirmButton = {
                TextButton(onClick = {
                    val result = runCatching { runtime.importKey(d.key) }
                    d.key.wipe()
                    dialog = if (result.isSuccess) null else Dialog.Message("鍵を保存できませんでした。")
                }) { Text("取り込む") }
            },
            dismissButton = { TextButton(onClick = { d.key.wipe(); dialog = null }) { Text("やめる") } },
        )
        Dialog.ConfirmUnlock -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("解錠しますか？") },
            text = { Text("ドアの鍵が開きます。結果が不明になっても、自動で再送はしません。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    runCommand(LockCommand.UNLOCK)
                }) { Text("解錠する") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
        Dialog.ConfirmEnableUnlock -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("解錠を有効にしますか？") },
            text = { Text("有効にすると、この画面と、登録済みの操作用スマホ（解錠用の鍵があるもの）からの解錠を受け付けます。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    runtime.setUnlockEnabled(true)
                }) { Text("有効にする") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
        is Dialog.ConfirmRevoke -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("「${d.record.name}」を失効させますか？") },
            text = { Text("このスマホからの操作をすべて受け付けなくなります。元には戻せません（使うには登録し直します）。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    runtime.revokeController(d.record)
                }) { Text("失効させる") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
        Dialog.ConfirmDeleteKey -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("鍵を削除しますか？") },
            text = { Text("この端末に保存した鍵だけを削除し、中継も止めます。SESAME本体や公式アプリの鍵には影響しません。") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    RelayService.stop(context)
                    runtime.deleteKey()
                }) { Text("削除する") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("やめる") } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun EventRow(entry: EventEntry) {
    Row {
        Text(formatTime(entry.timeMillis), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(8.dp))
        Text("${entry.kind.name} ${entry.detail}", style = MaterialTheme.typography.bodySmall)
    }
}

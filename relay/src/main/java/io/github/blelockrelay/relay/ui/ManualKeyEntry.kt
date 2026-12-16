package io.github.blelockrelay.relay.ui

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.blelockrelay.relay.core.ManualKeyParser
import io.github.blelockrelay.relay.core.QrError
import io.github.blelockrelay.relay.core.QrParseResult
import io.github.blelockrelay.relay.core.SesameKey

/**
 * Entry of the device UUID and secret key shown on the official developer page.
 * The fields use the password keyboard so the IME does not learn or suggest them.
 */
@Composable
fun ManualKeyEntryScreen(onParsed: (SesameKey) -> Unit, onRejected: (QrError) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var uuid by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val secret = rememberTextFieldState()
    var showSecret by remember { mutableStateOf(false) }
    var clearClipboard by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<QrError?>(null) }
    val noLearning = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)

    fun finish() {
        if (clearClipboard) context.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip()
        uuid = ""
        secret.clearText()
    }

    Column(
        modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("UUIDとシークレットキーを入力", style = MaterialTheme.typography.titleMedium)
        Text(
            "公式Web（biz.candyhouse.co）の「開発者向け」→「デモ」で SESAME 6 Pro を選ぶと表示される、" +
                "「デバイスUUID」と「デバイスシークレットキー」を入力してください。SESAME 6 Pro として取り込みます。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = uuid,
            onValueChange = { uuid = it.take(64); error = null },
            label = { Text("デバイスUUID") },
            singleLine = true,
            keyboardOptions = noLearning,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedSecureTextField(
            state = secret,
            label = { Text("デバイスシークレットキー") },
            inputTransformation = InputTransformation.maxLengthTrim(64),
            textObfuscationMode = if (showSecret) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = showSecret, onCheckedChange = { showSecret = it })
            Text("シークレットキーを表示")
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(64) },
            label = { Text("名前（任意。この画面での表示用）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = clearClipboard, onCheckedChange = { clearClipboard = it })
            Text("終わったらクリップボードを消去する")
        }
        error?.let { Text(Texts.qrError(it), color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                when (val r = ManualKeyParser.parse(uuid, secret.text.toString(), name)) {
                    is QrParseResult.Ok -> {
                        finish()
                        onParsed(r.key)
                    }
                    is QrParseResult.Err -> {
                        error = r.error
                        onRejected(r.error)
                    }
                }
            }) { Text("確認へ") }
            OutlinedButton(onClick = {
                finish()
                onCancel()
            }) { Text("やめる") }
        }
    }
}

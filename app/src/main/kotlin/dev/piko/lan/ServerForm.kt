package dev.piko.lan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.ui.components.CompactProgressIndicator
import dev.piko.ui.components.PikoDialog
import dev.piko.ui.components.PikoDialogConfirm
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTextField
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.components.TooltipIconButton
import kotlinx.coroutines.launch

private class PendingPair(val address: ServerAddress, val pin: String, val code: String, val manual: Boolean)

@Composable
internal fun ServerForm(
    server: SavedServer?,
    onBack: () -> Unit,
    onConnected: suspend (SavedServer) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(server?.address?.removePrefix("https://").orEmpty()) }
    var name by remember { mutableStateOf(server?.name.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingPair?>(null) }
    var error by remember { mutableStateOf<Problem?>(null) }
    val access = rememberLocalAccess { error = Problem.PERMISSION }

    fun submit(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                task()
            } catch (e: Exception) {
                error = e.problem()
            } finally {
                busy = false
            }
        }
    }

    fun invitation(raw: String) {
        val invite = Invitation.parse(raw)
        pending = PendingPair(ServerAddress.parse(invite.address), invite.fingerprint, invite.code, manual = false)
    }

    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) submit { invitation(readInvitationImage(context, uri)) }
    }
    val camera = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if (allowed) scanning = true else error = Problem.CAMERA
    }

    BackHandler(onBack = { if (scanning) scanning = false else onBack() })
    if (scanning) {
        ServerScanner(
            onCode = {
                scanning = false
                submit { invitation(it) }
            },
            onError = {
                scanning = false
                error = Problem.CAMERA
            },
            onBack = { scanning = false },
        )
        return
    }

    PikoScaffold(topBar = { PikoTopBar(title = if (server == null) addText() else editText(), onBackClick = onBack) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 550.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (server == null) {
                    Text(
                        text = tr("连接电脑", "Connect your computer", "パソコンに接続", "컴퓨터 연결", "連接電腦"),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = tr(
                            "手机和电脑连入同一局域网。在电脑的 Piko Server 管理页打开「设备管理」，生成配对码。",
                            "Use the same network on both devices. Open Devices in Piko Server on your computer and create a pairing code.",
                            "同じネットワークに接続し、パソコンの Piko Server の「デバイス」でコードを生成します。",
                            "같은 네트워크에 연결한 후 컴퓨터의 Piko Server 기기 메뉴에서 코드를 만드세요.",
                            "手機和電腦連入同一區域網路。在電腦的 Piko Server 管理頁開啟「裝置」，產生配對碼。",
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                error = null
                                if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    scanning = true
                                } else camera.launch(Manifest.permission.CAMERA)
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, null)
                            Spacer(Modifier.size(8.dp))
                            Text(tr("扫码配对", "Scan QR code", "QR コードをスキャン", "QR 코드 스캔", "掃碼配對"))
                        }
                        TooltipIconButton(
                            icon = Icons.Outlined.Image,
                            label = tr("从图片识别", "Scan from image", "画像から読み取る", "이미지에서 스캔", "從圖片辨識"),
                            enabled = !busy,
                            onClick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        )
                    }
                    HorizontalDivider()
                    Text(
                        tr("手动连接", "Connect manually", "手動で接続", "수동 연결", "手動連線"),
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    PikoTextField(
                        value = name, onValueChange = { name = it.take(64) },
                        label = tr("显示名称", "Display name", "表示名", "표시 이름", "顯示名稱"),
                        modifier = Modifier.fillMaxWidth(), enabled = !busy,
                    )
                }
                PikoTextField(
                    value = address,
                    onValueChange = { address = it.take(96); error = null },
                    label = tr("服务器地址", "Server address", "サーバーアドレス", "서버 주소", "伺服器位址"),
                    placeholder = "192.168.1.10:9528",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !busy,
                )
                if (server == null) {
                    PikoTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(8); error = null },
                        label = tr("8 位配对码", "8-digit pairing code", "8 桁のコード", "8자리 페어링 코드", "8 位配對碼"),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        enabled = !busy,
                    )
                }
                error?.let { Text(it.message(), color = MaterialTheme.colorScheme.error) }
                FilledTonalButton(
                    onClick = {
                        access {
                            submit {
                                val target = ServerAddress.parse(address)
                                if (server == null) {
                                    pending = PendingPair(target, discoverFingerprint(target), code, manual = true)
                                } else {
                                    val edited = server.copy(address = target.origin, name = name.trim())
                                    ServerApi(edited).use { it.check(edited.serverId) }
                                    onConnected(edited)
                                }
                            }
                        }
                    },
                    enabled = !busy && address.isNotBlank() && (if (server == null) code.length == 8 else name.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (busy) CompactProgressIndicator()
                    else Text(
                        if (server == null) tr("核对指纹", "Verify fingerprint", "指紋を確認", "지문 확인", "核對指紋")
                        else tr("验证并保存", "Verify and save", "確認して保存", "확인 후 저장", "驗證並儲存"),
                    )
                }
            }
        }
    }
    pending?.let { pair ->
        PikoDialog(
            onDismissRequest = { pending = null },
            title = { Text(tr("确认连接", "Confirm connection", "接続を確認", "연결 확인", "確認連線")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(pair.address.origin, style = MaterialTheme.typography.titleMedium)
                    if (pair.manual) {
                        Text(tr("与电脑上显示的 SHA-256 指纹逐位核对，完全一致再配对。", "Compare the complete SHA-256 fingerprint with your computer. Pair only if they match.", "パソコンの SHA-256 指紋と完全に一致する場合のみ続けてください。", "컴퓨터의 SHA-256 지문이 모두 일치하는지 확인하세요.", "請逐位核對電腦上的 SHA-256 指紋，完全一致再配對。"))
                    }
                    Text(pair.pin.chunked(16).joinToString("\n") { it.chunked(4).joinToString(" ") },
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                PikoDialogConfirm(
                    label = if (pair.manual) tr("一致，配对", "Match and pair", "一致してペアリング", "일치 및 페어링", "一致，配對")
                        else tr("配对", "Pair", "ペアリング", "페어링", "配對"),
                    onClick = {
                        pending = null
                        access {
                            submit {
                                val model = Build.MODEL.orEmpty().filterNot(Char::isISOControl).trim().ifBlank { "Android" }
                                onConnected(ServerApi.pair(pair.address, pair.pin, pair.code, model))
                            }
                        }
                    },
                )
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(cancelText()) } },
        )
    }
}

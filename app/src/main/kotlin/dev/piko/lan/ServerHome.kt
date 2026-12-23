package dev.piko.lan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.shared.log.PikoLog
import dev.piko.ui.components.FullScreenLoading
import dev.piko.ui.components.PikoDialog
import dev.piko.ui.components.PikoDialogConfirm
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.components.TooltipIconButton
import dev.piko.ui.platform.localServerLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

internal fun Exception.problem(): Problem = when (this) {
    is CancellationException -> throw this
    is ServerException -> problem
    is IOException -> connectionProblem()
    else -> {
        // Record the failure type only: exceptions may contain addresses or pairing credentials.
        PikoLog.w("LocalServer", "Device operation failed: ${javaClass.simpleName}")
        Problem.STORAGE
    }
}

internal fun Problem.message() = when (this) {
    Problem.ADDRESS -> tr("请使用管理页显示的局域网 IP 和端口", "Use the LAN IP and port shown on the computer", "パソコンに表示された LAN IP とポートを入力してください", "컴퓨터에 표시된 LAN IP와 포트를 입력하세요", "請使用管理頁顯示的區域網路 IP 和連接埠")
    Problem.INVITATION -> tr("没有识别到服务器配对码", "No server pairing code found", "ペアリングコードが見つかりません", "페어링 코드를 찾을 수 없습니다", "找不到伺服器配對碼")
    Problem.FINGERPRINT -> tr("服务器证书不匹配，请检查地址或重新配对", "Certificate mismatch. Check the address or pair again.", "証明書が一致しません。アドレスを確認するか再ペアリングしてください", "인증서가 일치하지 않습니다. 주소를 확인하거나 다시 연결하세요", "伺服器憑證不符，請檢查位址或重新配對")
    Problem.INVALID_CODE -> tr("配对码不正确", "Incorrect pairing code", "ペアリングコードが正しくありません", "페어링 코드가 올바르지 않습니다", "配對碼不正確")
    Problem.EXPIRED -> tr("配对码已失效，请在电脑上重新生成", "Generate a new pairing code on your computer", "パソコンでコードを再発行してください", "컴퓨터에서 코드를 다시 생성하세요", "配對碼已失效，請在電腦上重新產生")
    Problem.REVOKED -> tr("此设备已被移除，请重新配对", "This device was removed. Pair again.", "この端末は削除されました。再度ペアリングしてください", "이 기기가 삭제되었습니다. 다시 페어링하세요", "此裝置已被移除，請重新配對")
    Problem.MISSING -> tr("文件已变动或不再共享，请刷新目录", "File changed or unavailable. Refresh the folder.", "ファイルが変更されたか共有停止されました。更新してください", "파일이 변경되었거나 공유가 중지되었습니다. 새로고침하세요", "檔案已變動或不再共用，請重新整理目錄")
    Problem.OFFLINE -> tr("连接中断，请检查电脑服务和局域网", "Check the server and Wi-Fi connection", "サーバーと Wi-Fi 接続を確認してください", "서버와 Wi-Fi 연결을 확인하세요", "連線中斷，請檢查電腦服務和區域網路")
    Problem.STORAGE -> tr("本机保存失败，请检查设备存储", "Could not save on this device", "この端末に保存できません", "이 기기에 저장할 수 없습니다", "本機儲存失敗，請檢查裝置儲存空間")
    Problem.UNSUPPORTED -> tr("服务器版本或媒体格式不受支持", "Unsupported server version or media format", "サーバーまたはメディアの形式が未対応です", "지원되지 않는 서버 버전 또는 미디어 형식입니다", "不支援此伺服器版本或媒體格式")
    Problem.IMAGE -> tr("图片读取失败，请刷新目录后重试", "Couldn’t open this image. Refresh the folder and try again.", "画像を開けません。フォルダを更新してください", "이미지를 열지 못했습니다. 폴더를 새로고침하세요", "圖片讀取失敗，請重新整理目錄後再試")
    Problem.CAMERA -> tr("相机不可用，请允许相机权限、选择图片或手动连接", "Allow camera access, choose an image or connect manually", "カメラを許可するか、画像または手動で接続してください", "카메라를 허용하거나 이미지 또는 수동으로 연결하세요", "相機不可用，請允許相機權限、選擇圖片或手動連線")
    Problem.PERMISSION -> tr("请在应用权限中允许访问本地网络", "Allow local network access in app permissions", "権限設定でローカルネットワークを許可してください", "앱 권한에서 로컬 네트워크 접근을 허용하세요", "請在應用程式權限中允許存取區域網路")
}

internal fun cancelText() = tr("取消", "Cancel", "キャンセル", "취소", "取消")
internal fun addText() = tr("添加服务器", "Add server", "サーバーを追加", "서버 추가", "新增伺服器")
internal fun editText() = tr("编辑服务器", "Edit server", "サーバーを編集", "서버 편집", "編輯伺服器")
internal fun removeText() = tr("移除", "Remove", "削除", "삭제", "移除")
internal fun retryText() = tr("重试", "Retry", "再試行", "다시 시도", "重試")

/** Ask at the network action, never on launch or on the PikPak route. */
@Composable
internal fun rememberLocalAccess(onDenied: () -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var action by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        val pending = action
        action = null
        if (allowed) pending?.invoke() else onDenied()
    }
    return { connect ->
        if (Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) {
            action = connect
            permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else connect()
    }
}

@Composable
internal fun ServerHome(onExit: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val storage = remember(context) { ServerStorage(context) }
    var saved by remember { mutableStateOf<List<SavedServer>?>(null) }
    var active by remember { mutableStateOf<SavedServer?>(null) }
    var editing by remember { mutableStateOf<SavedServer?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<SavedServer?>(null) }
    var error by remember { mutableStateOf<Problem?>(null) }
    val scope = rememberCoroutineScope()
    val access = rememberLocalAccess { error = Problem.PERMISSION }

    LaunchedEffect(storage) { saved = storage.servers() }
    val servers = saved
    val server = active
    val edit = editing
    if (server != null) {
        key(server.serverId) {
            ServerBrowser(server, storage, onExit = { active = null }, onPairAgain = {
                active = null
                adding = true
            })
        }
        return
    }
    if (servers == null) {
        FullScreenLoading()
        return
    }
    if (adding || edit != null || servers.isEmpty()) {
        key(edit?.serverId) {
            ServerForm(
                server = edit,
                onBack = {
                    if (servers.isEmpty()) onExit() else {
                        adding = false
                        editing = null
                    }
                },
                onConnected = { result ->
                    storage.save(result)
                    saved = (servers.filterNot { it.serverId == result.serverId } + result).sortedBy { it.name }
                    active = result
                    adding = false
                    editing = null
                    error = null
                },
            )
        }
        return
    }

    BackHandler(onBack = onExit)
    PikoScaffold(topBar = { PikoTopBar(title = localServerLabel(), onBackClick = onExit) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                error?.let { Text(it.message(), color = MaterialTheme.colorScheme.error) }
                servers.forEach { entry ->
                    Surface(
                        onClick = { access { error = null; active = entry } },
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Dns, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(entry.address.removePrefix("https://"), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TooltipIconButton(Icons.Outlined.Edit, editText(), { editing = entry })
                            TooltipIconButton(Icons.Outlined.DeleteOutline, removeText(), { removing = entry })
                        }
                    }
                }
                Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Add, null)
                    Text(addText(), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
    removing?.let { entry ->
        PikoDialog(
            onDismissRequest = { removing = null },
            title = { Text(entry.name) },
            text = { Text(tr("只从这台手机移除连接和观看记录，电脑上的文件会保留。", "Remove this connection and its history from this phone? Your files stay on the computer.", "この端末から接続と履歴だけを削除します。元のファイルは残ります。", "이 휴대폰에서 연결과 기록만 삭제합니다. 원본 파일은 유지됩니다.", "只從這台手機移除連線和觀看記錄，電腦上的檔案會保留。")) },
            confirmButton = {
                PikoDialogConfirm(removeText(), onClick = {
                    removing = null
                    scope.launch {
                        try {
                            storage.remove(entry)
                            saved = servers - entry
                        } catch (e: Exception) {
                            error = e.problem()
                        }
                    }
                }, destructive = true)
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(cancelText()) } },
        )
    }
}

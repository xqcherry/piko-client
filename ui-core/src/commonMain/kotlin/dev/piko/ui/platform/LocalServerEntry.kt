package dev.piko.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import dev.piko.shared.i18n.tr

/** Only supplied by platforms that can pair with a local Piko server. */
val LocalOpenServer = staticCompositionLocalOf<(() -> Unit)?> { null }

fun localServerLabel() = tr("本地服务器", "Local server", "ローカルサーバー", "로컬 서버", "本機伺服器")

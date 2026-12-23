package dev.piko.lan

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.piko.shared.i18n.tr
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private fun decode(source: LuminanceSource): String? = try {
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
} catch (_: ReaderException) {
    null
}

internal suspend fun readInvitationImage(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    fun invalid(): Nothing = throw ServerException(Problem.INVITATION)
    if (uri.scheme != "content") invalid()
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val resolver = context.contentResolver
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth !in 1..24000 || options.outHeight !in 1..24000) invalid()
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1800) {
        options.inSampleSize *= 2
    }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: invalid()
    try {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        decode(RGBLuminanceSource(w, h, pixels)) ?: invalid()
    } finally {
        bitmap.recycle()
    }
}

private fun decodeFrame(image: ImageProxy): String? {
    val y = image.planes.firstOrNull() ?: return null
    if (y.pixelStride != 1) return null
    val buffer = y.buffer
    val bytes = ByteArray(buffer.remaining())
    if (bytes.size < (image.height - 1) * y.rowStride + image.width) return null
    buffer.get(bytes)
    return decode(PlanarYUVLuminanceSource(bytes, y.rowStride, image.height, 0, 0, image.width, image.height, false))
}

@Composable
internal fun ServerScanner(onCode: (String) -> Unit, onError: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val code by rememberUpdatedState(onCode)
    val error by rememberUpdatedState(onError)
    val preview = remember(context) { PreviewView(context) }
    DisposableEffect(owner, preview) {
        val active = AtomicBoolean(true)
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val camera = LifecycleCameraController(context)
        var last = 0L
        fun fail() {
            if (active.compareAndSet(true, false)) error()
        }
        try {
            camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            camera.setImageAnalysisAnalyzer(executor) { image ->
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (active.get() && now - last > 180) {
                        last = now
                        val text = decodeFrame(image)
                        if (text != null) main.execute {
                            if (active.compareAndSet(true, false)) code(text)
                        }
                    }
                } finally {
                    image.close()
                }
            }
            preview.controller = camera
            camera.bindToLifecycle(owner)
            val initialization = camera.initializationFuture
            initialization.addListener({
                try {
                    initialization.get()
                } catch (_: Exception) {
                    fail()
                }
            }, main)
        } catch (_: Exception) {
            fail()
        }
        onDispose {
            active.set(false)
            camera.clearImageAnalysisAnalyzer()
            camera.unbind()
            preview.controller = null
            executor.shutdown()
        }
    }
    PikoScaffold(topBar = {
        PikoTopBar(tr("扫码配对", "Scan QR code", "QR コードをスキャン", "QR 코드 스캔", "掃碼配對"), onBackClick = onBack)
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Text(
                    tr("对准电脑上的配对二维码", "Point at the QR code on your computer", "パソコンの QR コードを写してください", "컴퓨터의 QR 코드를 비추세요", "對準電腦上的配對 QR 碼"),
                    Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
    }
}

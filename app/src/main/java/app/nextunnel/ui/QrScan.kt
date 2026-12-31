package app.nextunnel.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.nextunnel.R
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen camera QR scanner. Camera2 + the ZXing already bundled for
 * QR-image import, so no extra library. Calls [onResult] once with the
 * decoded text; the caller imports it exactly like a QR image.
 */
@Composable
fun QrScanScreen(onResult: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var flash by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        if (!ok) {
            android.widget.Toast.makeText(
                context, tr("Camera permission denied"), android.widget.Toast.LENGTH_LONG,
            ).show()
            onClose()
        }
    }
    LaunchedEffect(Unit) { if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            CameraPreview(flash = flash, onResult = onResult)
        }
        // Scan frame
        Box(
            Modifier.align(Alignment.Center).size(250.dp)
                .border(2.dp, Color(0xFF5FD3A5), RoundedCornerShape(24.dp)),
        )
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("Scan QR"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(tr("Point the camera at a config QR code"), color = Color(0xFF9AA3B2), fontSize = 13.sp)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScanButton(R.drawable.ic_tabler_x, tr("Close")) { onClose() }
            ScanButton(
                R.drawable.ic_tabler_bolt,
                if (flash) tr("Flash on") else tr("Flash"),
            ) { flash = !flash }
        }
    }
}

@Composable
private fun ScanButton(icon: Int, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF15181F).copy(alpha = 0.85f))
            .motionClickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CameraPreview(flash: Boolean, onResult: (String) -> Unit) {
    val context = LocalContext.current
    val done = remember { AtomicBoolean(false) }
    val controller = remember { CameraController(context, onError = {
        android.widget.Toast.makeText(
            context, tr("Camera failed to start"), android.widget.Toast.LENGTH_LONG,
        ).show()
    }) { text ->
        // Ignore foreign barcodes instead of closing on any code.
        val t = text.trim()
        val configLike = listOf("nex://", "vless://", "vmess://", "trojan://", "ss://", "ssh://")
            .any { t.startsWith(it, ignoreCase = true) }
        if (configLike && done.compareAndSet(false, true)) onResult(text)
    } }
    DisposableEffect(Unit) { onDispose { controller.close() } }
    LaunchedEffect(flash) { controller.setFlash(flash) }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { view ->
                view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surface: android.graphics.SurfaceTexture, w: Int, h: Int,
                    ) = controller.open(view)
                    override fun onSurfaceTextureSizeChanged(
                        surface: android.graphics.SurfaceTexture, w: Int, h: Int,
                    ) = Unit
                    override fun onSurfaceTextureDestroyed(
                        surface: android.graphics.SurfaceTexture,
                    ) = true
                    override fun onSurfaceTextureUpdated(
                        surface: android.graphics.SurfaceTexture,
                    ) = Unit
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private class CameraController(
    private val context: Context,
    private val onError: () -> Unit = {},
    private val onDecoded: (String) -> Unit,
) {
    private val thread = HandlerThread("qr-scan").apply { start() }
    private val handler = Handler(thread.looper)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var flashOn = false
    private var previewSurface: Surface? = null
    @Volatile private var closed = false

    fun open(view: TextureView) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: manager.cameraIdList.firstOrNull() ?: run { onError(); return }
        val characteristics = manager.getCameraCharacteristics(cameraId)
        val sizes = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val size = sizes.filter { it.width <= 1280 }
            .maxByOrNull { it.width * it.height } ?: sizes.firstOrNull() ?: return
        reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        reader?.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val data = ByteArray(buffer.remaining())
                buffer.get(data)
                val source = PlanarYUVLuminanceSource(
                    data, plane.rowStride, image.height,
                    0, 0, image.width, image.height, false,
                )
                val text = runCatching {
                    MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text
                }.getOrNull()
                if (text != null && !closed) onDecoded(text)
            } finally {
                image.close()
            }
        }, handler)

        val texture = view.surfaceTexture ?: return
        texture.setDefaultBufferSize(size.width, size.height)
        val previewSurface = Surface(texture).also { this.previewSurface = it }
        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) { camera.close(); return }
                    device = camera
                    val surfaces = listOf(previewSurface, reader!!.surface)
                    @Suppress("DEPRECATION")
                    camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s
                            startRepeating(camera, s, previewSurface)
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { onError() }
                    }, handler)
                }
                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); onError() }
            }, handler)
        } catch (_: SecurityException) {
            onError()
            // Permission revoked between check and open; screen stays black.
        }
    }

    private fun startRepeating(camera: CameraDevice, s: CameraCaptureSession, preview: Surface) {
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(preview)
            reader?.surface?.let { addTarget(it) }
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(
                CaptureRequest.FLASH_MODE,
                if (flashOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
            )
        }.build()
        runCatching { s.setRepeatingRequest(request, null, handler) }
    }

    fun setFlash(on: Boolean) {
        flashOn = on
        val camera = device ?: return
        val s = session ?: return
        // Rebuild the repeating request with the new flash mode; targets are
        // re-added by the session's existing surfaces via a fresh request.
        handler.post {
            runCatching {
                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    previewSurface?.let { addTarget(it) }
                    reader?.surface?.let { addTarget(it) }
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(
                        CaptureRequest.FLASH_MODE,
                        if (on) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
                    )
                }.build()
                s.setRepeatingRequest(request, null, handler)
            }
        }
    }

    fun close() {
        closed = true
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        thread.quitSafely()
    }
}

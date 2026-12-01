package com.lypix66.carnetvente

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Resizes (long edge 1600 px) and saves a JPEG. */
fun saveJpeg(src: Bitmap, rotation: Int, file: File): String {
    val scale = minOf(1f, 1600f / maxOf(src.width, src.height))
    val m = Matrix().apply { postRotate(rotation.toFloat()); postScale(scale, scale) }
    val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    return file.absolutePath
}

fun importImage(context: Context, uri: Uri, file: File): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { saveJpeg(it, 0, file) }
}.getOrNull()

/**
 * Full-screen in-app camera. Uses the back lenses directly and skips any lens that already failed
 * on this phone, so it works even when the system camera app does not.
 */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraCapture(newFile: () -> File, onPhoto: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    val previewView = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var ids by remember { mutableStateOf<List<String>>(emptyList()) }
    var lensId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val broken = prefs.getStringSet("broken", emptySet())!!
        ids = provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }.map { Camera2CameraInfo.from(it).cameraId }
        lensId = prefs.getString("lens", null)?.takeIf { it in ids && it !in broken } ?: ids.firstOrNull { it !in broken } ?: ids.firstOrNull()
    }
    LaunchedEffect(lensId) {
        val id = lensId ?: return@LaunchedEffect
        val provider = ProcessCameraProvider.awaitInstance(context)
        provider.unbindAll()
        try {
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val cam = provider.bindToLifecycle(owner, CameraSelector.Builder().addCameraFilter { l -> l.filter { Camera2CameraInfo.from(it).cameraId == id } }.build(), preview, ic)
            capture = ic
            prefs.edit().putString("lens", id).apply()
            cam.cameraInfo.cameraState.observe(owner) { st ->
                if (st.error != null && lensId == id) {
                    val broken = prefs.getStringSet("broken", emptySet())!! + id
                    prefs.edit().putStringSet("broken", broken).apply()
                    ids.firstOrNull { it !in broken }?.let { lensId = it; message = "Objectif indisponible, passage à un autre." }
                }
            }
        } catch (e: Exception) {
            message = "Caméra indisponible. Utilise la galerie."
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        IconButton(onClick = onClose, modifier = Modifier.systemBarsPadding().padding(8.dp)) { Icon(Icons.Rounded.Close, "Fermer", tint = Color.White) }
        if (ids.size > 1) Row(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ids.forEachIndexed { i, id ->
                Text("${i + 1}", color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(CircleShape)
                    .background(if (id == lensId) Color(0xFF8B5CF6) else Color(0x88000000)).clickable { lensId = id }.padding(horizontal = 11.dp, vertical = 6.dp))
            }
        }
        message?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).background(Color(0xAA000000)).padding(10.dp)) }
        Box(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 32.dp).size(80.dp).clip(CircleShape)
                .border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape).background(Color.White)
                .clickable {
                    capture?.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val rotation = image.imageInfo.rotationDegrees
                            val bmp = image.toBitmap(); image.close()
                            scope.launch { onPhoto(withContext(Dispatchers.IO) { saveJpeg(bmp, rotation, newFile()) }) }
                        }
                        override fun onError(exception: ImageCaptureException) { message = "Échec de la photo, réessaie." }
                    })
                },
        )
    }
}

package com.lypix66.cameraperso

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.ScaleGestureDetector
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Violet = Color(0xFF8B5CF6)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Violet)) { CameraApp() } }
    }
}

data class Lens(val id: String, val label: String, val info: CameraInfo)

enum class QualityLevel(val label: String, val size: Size?) {
    LOW("Basse 2 MP", Size(1600, 1200)),
    STANDARD("Standard 12 MP", Size(4000, 3000)),
    MAX("Max", null),
}

@OptIn(ExperimentalCamera2Interop::class)
private fun describe(info: CameraInfo, index: Int): Lens {
    val c2 = Camera2CameraInfo.from(info)
    val facing = when (c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)) {
        CameraCharacteristics.LENS_FACING_BACK -> "Arrière"
        CameraCharacteristics.LENS_FACING_FRONT -> "Avant"
        else -> "Externe"
    }
    val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
    val label = "$facing ${index + 1}" + (focal?.let { " · %.1f mm".format(it) } ?: "") + " (id ${c2.cameraId})"
    return Lens(c2.cameraId, label, info)
}

@OptIn(ExperimentalCamera2Interop::class)
private fun selectorFor(id: String) = CameraSelector.Builder()
    .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == id } }
    .build()

private fun errorText(code: Int): String = when (code) {
    CameraState.ERROR_CAMERA_IN_USE -> "caméra utilisée par une autre application"
    CameraState.ERROR_MAX_CAMERAS_IN_USE -> "trop de caméras ouvertes"
    CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> "erreur récupérable"
    CameraState.ERROR_STREAM_CONFIG -> "configuration refusée (essaie une qualité plus basse)"
    CameraState.ERROR_CAMERA_DISABLED -> "caméra désactivée par le système"
    CameraState.ERROR_CAMERA_FATAL_ERROR -> "erreur matérielle fatale"
    CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "mode Ne pas déranger"
    else -> "erreur inconnue"
}

@SuppressLint("ClickableViewAccessibility", "MissingPermission")
@Composable
fun CameraApp() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var hasCamera by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCamera = granted(Manifest.permission.CAMERA)
    }
    LaunchedEffect(Unit) {
        if (!hasCamera) askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var lenses by remember { mutableStateOf<List<Lens>>(emptyList()) }
    var lensId by remember { mutableStateOf<String?>(null) }
    var quality by remember { mutableStateOf(QualityLevel.STANDARD) }
    var videoMode by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var status by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    val previewView = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }

    LaunchedEffect(hasCamera) {
        if (!hasCamera) return@LaunchedEffect
        val p = ProcessCameraProvider.awaitInstance(context)
        provider = p
        lenses = p.availableCameraInfos.mapIndexed { i, info -> describe(info, i) }
        lensId = lenses.firstOrNull { it.label.startsWith("Arrière") }?.id ?: lenses.firstOrNull()?.id
    }

    // (Re)bind the camera whenever the lens, quality or mode changes.
    LaunchedEffect(provider, lensId, quality, videoMode) {
        val p = provider ?: return@LaunchedEffect
        val id = lensId ?: return@LaunchedEffect
        p.unbindAll()
        status = null
        try {
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val useCase = if (videoMode) {
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                VideoCapture.withOutput(recorder).also { videoCapture = it; imageCapture = null }
            } else {
                val resolution = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        quality.size?.let { ResolutionStrategy(it, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER) }
                            ?: ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY,
                    ).build()
                ImageCapture.Builder()
                    .setCaptureMode(if (quality == QualityLevel.MAX) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(resolution)
                    .setFlashMode(flash)
                    .build().also { imageCapture = it; videoCapture = null }
            }
            val cam = p.bindToLifecycle(owner, selectorFor(id), preview, useCase)
            camera = cam
            cam.cameraInfo.cameraState.observe(owner) { state ->
                state.error?.let { status = "Erreur caméra : ${errorText(it.code)} (code ${it.code})" }
            }
        } catch (e: Exception) {
            status = "Impossible d'ouvrir cet objectif : ${e.message ?: e.javaClass.simpleName}. Essaie un autre objectif ou une qualité plus basse."
        }
    }

    LaunchedEffect(flash) { imageCapture?.flashMode = flash }

    // Pinch to zoom, tap to focus.
    LaunchedEffect(previewView) {
        val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                val current = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                cam.cameraControl.setZoomRatio(current * detector.scaleFactor)
                return true
            }
        })
        previewView.setOnTouchListener { _, event ->
            scale.onTouchEvent(event)
            if (event.action == android.view.MotionEvent.ACTION_UP && !scale.isInProgress) {
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
            }
            true
        }
    }

    fun mediaValues(name: String, mime: String, folder: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
    }

    fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun takePhoto() {
        val capture = imageCapture ?: return
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaValues("IMG_${stamp()}.jpg", "image/jpeg", "DCIM/CameraPerso"),
        ).build()
        capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                Toast.makeText(context, "Photo enregistrée dans la Galerie", Toast.LENGTH_SHORT).show()
            }
            override fun onError(e: ImageCaptureException) {
                status = "Échec de la photo (code ${e.imageCaptureError}) : ${e.message}. Essaie la qualité « Basse »."
            }
        })
    }

    fun toggleVideo() {
        recording?.let { it.stop(); recording = null; return }
        val vc = videoCapture ?: return
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(mediaValues("VID_${stamp()}.mp4", "video/mp4", "DCIM/CameraPerso")).build()
        var pending = vc.output.prepareRecording(context, output)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                if (event.hasError()) status = "Échec de la vidéo (code ${event.error})"
                else Toast.makeText(context, "Vidéo enregistrée dans la Galerie", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!hasCamera) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Autorise l'accès à la caméra.", color = Color.White)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) { Text("Autoriser") }
            }
            return@Box
        }
        AndroidView({ previewView }, Modifier.fillMaxSize())

        Column(Modifier.fillMaxWidth().systemBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Caméra Perso", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                if (!videoMode) IconButton(onClick = {
                    flash = when (flash) { ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF }
                }) {
                    Icon(when (flash) { ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn; ImageCapture.FLASH_MODE_AUTO -> Icons.Rounded.FlashAuto; else -> Icons.Rounded.FlashOff }, "Flash", tint = Color.White)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lenses.forEach { l -> Chip(l.label, l.id == lensId) { lensId = l.id } }
            }
            if (!videoMode) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QualityLevel.entries.forEach { q -> Chip(q.label, q == quality) { quality = q } }
                }
            }
            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Color(0xFFFFB4AB), fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xCC000000)).padding(10.dp))
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Photo", !videoMode) { if (recording == null) videoMode = false }
                Chip("Vidéo", videoMode) { videoMode = true }
            }
            Spacer(Modifier.height(16.dp))
            val recordingNow = recording != null
            Box(
                Modifier.size(78.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                    .background(if (videoMode) Color(0xFFE53935) else Color.White)
                    .clickable { if (videoMode) toggleVideo() else takePhoto() },
                contentAlignment = Alignment.Center,
            ) {
                if (recordingNow) Box(Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) Violet else Color(0x99000000))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

package com.lypix66.cameraperso

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val Accent = Color(0xFF8B5CF6)
private val Glass = Color(0x99000000)

data class Lens(val id: String, val back: Boolean, val eqFocal: Float, val info: CameraInfo, val zoomLabel: String = "")

@OptIn(ExperimentalCamera2Interop::class)
private fun lensesOf(provider: ProcessCameraProvider): List<Lens> {
    val raw = provider.availableCameraInfos.map { info ->
        val c2 = Camera2CameraInfo.from(info)
        val back = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
        val sensorWidth = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
        // 35 mm-equivalent focal length: comparable between lenses with different sensors.
        val eq = if (sensorWidth > 0f) focal * 36f / sensorWidth else focal
        Lens(c2.cameraId, back, eq, info)
    }
    val reference = raw.firstOrNull { it.back && it.id == "0" }?.eqFocal
        ?: raw.filter { it.back }.map { it.eqFocal }.sorted().let { it.getOrNull(it.size / 2) } ?: 1f
    return raw.map { l ->
        val r = if (reference > 0f) l.eqFocal / reference else 1f
        val label = if (!l.back) "Avant" else if ((r * 10).roundToInt() % 10 == 0) "${r.roundToInt()}x" else "%.1fx".format(Locale.US, r)
        l.copy(zoomLabel = label)
    }.sortedWith(compareBy({ !it.back }, { it.eqFocal }))
}

@OptIn(ExperimentalCamera2Interop::class)
private fun selectorFor(id: String) = CameraSelector.Builder()
    .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == id } }
    .build()

private fun extensionOf(mode: Mode): Int? = when (mode) {
    Mode.NIGHT -> ExtensionMode.NIGHT
    Mode.PORTRAIT -> ExtensionMode.BOKEH
    Mode.HDR -> ExtensionMode.HDR
    else -> null
}

private fun errorText(code: Int): String = when (code) {
    CameraState.ERROR_CAMERA_IN_USE -> "objectif occupé par le système"
    CameraState.ERROR_MAX_CAMERAS_IN_USE -> "trop de caméras ouvertes"
    CameraState.ERROR_STREAM_CONFIG -> "résolution refusée"
    CameraState.ERROR_CAMERA_DISABLED -> "caméra désactivée"
    CameraState.ERROR_CAMERA_FATAL_ERROR -> "erreur matérielle"
    CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "mode Ne pas déranger"
    else -> "erreur"
}

@SuppressLint("ClickableViewAccessibility", "MissingPermission")
@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val prefs = remember { CameraPrefs(context) }
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun haptic() = view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

    var hasCamera by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasCamera = granted(Manifest.permission.CAMERA) }
    LaunchedEffect(Unit) { if (!hasCamera) askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var extensions by remember { mutableStateOf<ExtensionsManager?>(null) }
    var lenses by remember { mutableStateOf<List<Lens>>(emptyList()) }
    var broken by remember { mutableStateOf(prefs.brokenLenses) }
    var lensId by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(Mode.PHOTO) }
    var availableModes by remember { mutableStateOf(listOf(Mode.PHOTO, Mode.VIDEO)) }
    var quality by remember { mutableStateOf(prefs.quality) }
    var videoQuality by remember { mutableStateOf(prefs.videoQuality) }
    var ratio by remember { mutableStateOf(prefs.ratio) }
    var grid by remember { mutableStateOf(prefs.grid) }
    var timer by remember { mutableIntStateOf(prefs.timer) }
    var flash by remember { mutableIntStateOf(prefs.flash) }
    var message by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recordSeconds by remember { mutableStateOf(0L) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showExposure by remember { mutableStateOf(false) }
    var exposure by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var lastMime by remember { mutableStateOf("image/jpeg") }
    var thumbnail by remember { mutableStateOf<Bitmap?>(null) }
    var observed by remember { mutableStateOf<LiveData<CameraState>?>(null) }
    val shutterFlash = remember { Animatable(0f) }
    val previewView = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val currentLens = lenses.firstOrNull { it.id == lensId }

    fun firstGoodBack(exclude: Set<String>): String? =
        lenses.firstOrNull { it.back && it.id !in exclude && it.zoomLabel == "1x" }?.id
            ?: lenses.filter { it.back && it.id !in exclude }.minByOrNull { kotlin.math.abs(it.eqFocal - 26f) }?.id
            ?: lenses.firstOrNull { it.id !in exclude }?.id

    /** A lens failed: remember it and move to a working one, so the app always opens on something usable. */
    fun onLensFailure(id: String, reason: String) {
        broken = broken + id
        prefs.brokenLenses = broken
        val next = firstGoodBack(broken)
        if (next != null && next != id) {
            message = "Objectif ${lenses.firstOrNull { it.id == id }?.zoomLabel ?: id} indisponible ($reason). Passage à un autre objectif."
            lensId = next
        } else message = "Caméra indisponible : $reason"
    }

    LaunchedEffect(hasCamera) {
        if (!hasCamera) return@LaunchedEffect
        val p = ProcessCameraProvider.awaitInstance(context)
        provider = p
        lenses = lensesOf(p)
        extensions = runCatching { withContext(Dispatchers.IO) { ExtensionsManager.getInstanceAsync(context, p).get() } }.getOrNull()
        lensId = prefs.lensId?.takeIf { id -> lenses.any { it.id == id } && id !in broken } ?: firstGoodBack(broken)
    }

    // Which extra modes does this lens support?
    LaunchedEffect(lensId, extensions) {
        val id = lensId ?: return@LaunchedEffect
        val ext = extensions
        val extra = if (ext == null) emptyList() else listOf(Mode.NIGHT, Mode.PORTRAIT, Mode.HDR).filter { m ->
            runCatching { ext.isExtensionAvailable(selectorFor(id), extensionOf(m)!!) }.getOrDefault(false)
        }
        availableModes = Mode.entries.filter { it == Mode.PHOTO || it == Mode.VIDEO || it in extra }
        if (mode !in availableModes) mode = Mode.PHOTO
    }

    // (Re)bind on every setting change.
    LaunchedEffect(provider, lensId, mode, quality, ratio, videoQuality) {
        val p = provider ?: return@LaunchedEffect
        val id = lensId ?: return@LaunchedEffect
        prefs.lensId = id
        observed?.removeObservers(owner)
        p.unbindAll()
        try {
            val aspect = if (ratio == Ratio.R4_3) AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
            val preview = Preview.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspect).build())
                .build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val baseSelector = selectorFor(id)
            val useCase = if (mode == Mode.VIDEO) {
                val q = when (videoQuality) { VideoQuality.UHD -> Quality.UHD; VideoQuality.FHD -> Quality.FHD; VideoQuality.HD -> Quality.HD }
                val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
                VideoCapture.withOutput(recorder).also { videoCapture = it; imageCapture = null }
            } else {
                val size = quality.size?.let { if (ratio == Ratio.R16_9) Size(it.width, it.width * 9 / 16) else it }
                val res = ResolutionSelector.Builder().setAspectRatioStrategy(aspect).setResolutionStrategy(
                    size?.let { ResolutionStrategy(it, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER) } ?: ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY,
                ).build()
                ImageCapture.Builder()
                    .setCaptureMode(if (quality == QualityLevel.MAX) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(res).setFlashMode(flash).build()
                    .also { imageCapture = it; videoCapture = null }
            }
            val selector = extensionOf(mode)?.let { m -> runCatching { extensions?.getExtensionEnabledCameraSelector(baseSelector, m) }.getOrNull() } ?: baseSelector
            val cam = p.bindToLifecycle(owner, selector, preview, useCase)
            camera = cam
            exposure = cam.cameraInfo.exposureState.exposureCompensationIndex
            cam.cameraInfo.zoomState.observe(owner) { zoom = it.zoomRatio }
            if (mode == Mode.VIDEO) cam.cameraControl.enableTorch(flash == ImageCapture.FLASH_MODE_ON)
            val live = cam.cameraInfo.cameraState
            observed = live
            live.observe(owner) { state ->
                val err = state.error ?: return@observe
                when (err.code) {
                    CameraState.ERROR_STREAM_CONFIG -> if (quality != QualityLevel.LOW) {
                        message = "Résolution refusée : passage en 2 MP."
                        quality = QualityLevel.LOW; prefs.quality = quality
                    } else onLensFailure(id, errorText(err.code))
                    CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_CAMERA_FATAL_ERROR, CameraState.ERROR_MAX_CAMERAS_IN_USE ->
                        onLensFailure(id, errorText(err.code))
                    else -> message = "Caméra : ${errorText(err.code)} (code ${err.code})"
                }
            }
        } catch (e: Exception) {
            onLensFailure(id, e.message ?: "ouverture impossible")
        }
    }

    LaunchedEffect(flash, camera) {
        imageCapture?.flashMode = flash
        if (mode == Mode.VIDEO) camera?.cameraControl?.enableTorch(flash == ImageCapture.FLASH_MODE_ON)
    }
    LaunchedEffect(message) { if (message != null) { delay(5_000); message = null } }
    LaunchedEffect(focusPoint) { if (focusPoint != null) { delay(1_200); focusPoint = null } }

    fun loadThumbnail(uri: Uri, mime: String) {
        lastUri = uri; lastMime = mime
        if (Build.VERSION.SDK_INT >= 29) scope.launch {
            thumbnail = withContext(Dispatchers.IO) { runCatching { context.contentResolver.loadThumbnail(uri, Size(240, 240), null) }.getOrNull() }
        }
    }

    fun values(name: String, mime: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/CameraPerso")
    }
    fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun capturePhoto() {
        val capture = imageCapture ?: return
        val options = ImageCapture.OutputFileOptions.Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values("IMG_${stamp()}.jpg", "image/jpeg")).build()
        scope.launch { shutterFlash.snapTo(0.8f); shutterFlash.animateTo(0f, tween(250)) }
        capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) { output.savedUri?.let { loadThumbnail(it, "image/jpeg") } }
            override fun onError(e: ImageCaptureException) {
                message = if (quality != QualityLevel.LOW) "Échec de la photo : essaie la qualité 2 MP." else "Échec de la photo (code ${e.imageCaptureError})."
            }
        })
    }

    fun toggleVideo() {
        recording?.let { it.stop(); recording = null; return }
        val vc = videoCapture ?: return
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values("VID_${stamp()}.mp4", "video/mp4")).build()
        var pending = vc.output.prepareRecording(context, output)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recordSeconds = 0
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> recordSeconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    if (event.hasError() && event.error != VideoRecordEvent.Finalize.ERROR_NONE) message = "Échec de la vidéo (code ${event.error})."
                    else loadThumbnail(event.outputResults.outputUri, "video/mp4")
                }
                else -> Unit
            }
        }
    }

    fun shutter() {
        haptic()
        if (mode == Mode.VIDEO) { toggleVideo(); return }
        if (countdown != null) return
        if (timer == 0) capturePhoto()
        else scope.launch {
            for (s in timer downTo 1) { countdown = s; delay(1_000) }
            countdown = null
            capturePhoto()
        }
    }
    val shutterAction by rememberUpdatedState(::shutter)
    LaunchedEffect(Unit) { Shutter.presses.collect { shutterAction() } }

    // Pinch to zoom, tap to focus.
    LaunchedEffect(previewView) {
        val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                cam.cameraControl.setZoomRatio((cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f) * detector.scaleFactor)
                return true
            }
        })
        previewView.setOnTouchListener { _, event ->
            scale.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && event.pointerCount == 1 && !scale.isInProgress) {
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                focusPoint = Offset(event.x, event.y)
            }
            true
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
        if (grid) Canvas(Modifier.fillMaxSize()) {
            val c = Color.White.copy(alpha = 0.35f)
            for (i in 1..2) {
                drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
                drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
            }
        }
        focusPoint?.let { p ->
            val density = LocalDensity.current
            val half = with(density) { 32.dp.toPx() }
            Canvas(Modifier.offset { IntOffset((p.x - half).toInt(), (p.y - half).toInt()) }.size(64.dp)) {
                drawCircle(Color(0xFFFFD54F), style = Stroke(2.dp.toPx()))
            }
        }
        Box(Modifier.fillMaxSize().alpha(shutterFlash.value).background(Color.White))
        countdown?.let { Text("$it", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center)) }

        // Top bar.
        Column(Modifier.fillMaxWidth().background(Color(0x66000000)).systemBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TopIcon(when (flash) { ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn; ImageCapture.FLASH_MODE_AUTO -> Icons.Rounded.FlashAuto; else -> Icons.Rounded.FlashOff }) {
                    flash = when (flash) {
                        ImageCapture.FLASH_MODE_OFF -> if (mode == Mode.VIDEO) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_AUTO
                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                        else -> ImageCapture.FLASH_MODE_OFF
                    }; prefs.flash = flash
                }
                if (mode != Mode.VIDEO) TopIcon(if (timer == 0) Icons.Rounded.TimerOff else Icons.Rounded.Timer, if (timer > 0) "${timer}s" else null) {
                    timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }; prefs.timer = timer
                }
                TopText(ratio.label) { if (recording == null) { ratio = if (ratio == Ratio.R4_3) Ratio.R16_9 else Ratio.R4_3; prefs.ratio = ratio } }
                if (mode == Mode.VIDEO) TopText(videoQuality.label) {
                    if (recording == null) { videoQuality = VideoQuality.entries[(videoQuality.ordinal + 1) % VideoQuality.entries.size]; prefs.videoQuality = videoQuality }
                } else TopText(quality.label) { quality = QualityLevel.entries[(quality.ordinal + 1) % QualityLevel.entries.size]; prefs.quality = quality }
                TopIcon(if (grid) Icons.Rounded.Grid3x3 else Icons.Rounded.GridOff) { grid = !grid; prefs.grid = grid }
                TopIcon(Icons.Rounded.WbSunny, if (exposure != 0) (if (exposure > 0) "+$exposure" else "$exposure") else null, active = showExposure) { showExposure = !showExposure }
            }
            AnimatedVisibility(showExposure, enter = fadeIn(), exit = fadeOut()) {
                val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                if (range != null && range.upper > range.lower) {
                    Slider(
                        value = exposure.toFloat(), valueRange = range.lower.toFloat()..range.upper.toFloat(),
                        steps = (range.upper - range.lower - 1).coerceAtLeast(0),
                        onValueChange = { v -> exposure = v.roundToInt(); camera?.cameraControl?.setExposureCompensationIndex(exposure) },
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFFFD54F), activeTrackColor = Color(0xFFFFD54F)),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else Text("Exposition non réglable sur cet objectif", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
            }
            message?.let {
                Text(it, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xCC5B21B6)).padding(10.dp))
            }
        }

        if (recording != null) {
            Text(
                "● %02d:%02d".format(recordSeconds / 60, recordSeconds % 60), color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(top = 64.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE53935)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        // Bottom controls.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000)).systemBarsPadding().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val backLenses = lenses.filter { it.back }
            if (currentLens?.back == true && backLenses.size > 1) {
                Row(Modifier.clip(CircleShape).background(Glass).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    backLenses.forEach { l ->
                        val selected = l.id == lensId
                        val label = if (selected && zoom > 1.05f) "%.1fx".format(Locale.US, zoom * (l.zoomLabel.removeSuffix("x").toFloatOrNull() ?: 1f)) else l.zoomLabel
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(if (selected) Color(0xDDFFFFFF) else Color.Transparent)
                                .clickable(enabled = recording == null) { haptic(); lensId = l.id; if (l.id in broken) message = "Cet objectif a déjà échoué sur ce téléphone." },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label + if (l.id in broken) "!" else "", color = if (selected) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                availableModes.forEach { m ->
                    Text(
                        m.label.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        color = if (m == mode) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.clickable(enabled = recording == null) { haptic(); mode = m }.padding(vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF222222)).border(2.dp, Color.White, RoundedCornerShape(14.dp))
                        .clickable(enabled = lastUri != null) {
                            lastUri?.let { uri ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, lastMime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                            }
                        },
                ) { thumbnail?.let { Image(it.asImageBitmap(), "Dernière photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }

                val pressScale by animateFloatAsState(if (recording != null) 0.9f else 1f, label = "shutter")
                Box(
                    Modifier.size((80 * pressScale).dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp).clip(CircleShape)
                        .background(if (mode == Mode.VIDEO) Color(0xFFE53935) else Color.White).clickable { shutter() },
                    contentAlignment = Alignment.Center,
                ) { if (recording != null) Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(Color.White)) }

                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(Color(0x55FFFFFF)).clickable(enabled = recording == null) {
                        haptic()
                        lensId = if (currentLens?.back != false) lenses.firstOrNull { !it.back && it.id !in broken }?.id ?: lensId
                        else firstGoodBack(broken)
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Cameraswitch, "Changer de caméra", tint = Color.White) }
            }
        }
    }
}

@Composable
private fun TopIcon(icon: ImageVector, badge: String? = null, active: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (active) Accent else Color.Transparent).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        badge?.let { Spacer(Modifier.width(2.dp)); Text(it, color = Color.White, fontSize = 11.sp) }
    }
}

@Composable
private fun TopText(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

package com.lypix66.reventescan

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val Bg = Color(0xFF07070C)
private val Card = Color(0xFF15151F)
private val Accent = Color(0xFF22C55E)
private val Violet = Color(0xFF8B5CF6)
private val Muted = Color(0xFF9CA3AF)
private val Danger = Color(0xFFF87171)
private val Warn = Color(0xFFFBBF24)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Card)) { App() } }
    }
}

private enum class Screen { SCAN, RESULT, HISTORY, SETTINGS }

private class Photo(val jpeg: ByteArray, val thumb: Bitmap)

/** Downscales to the size the vision model actually uses (long edge 1568 px) and re-encodes as JPEG. */
private fun toJpeg(src: Bitmap, rotation: Int = 0): Photo {
    val scale = minOf(1f, 1568f / maxOf(src.width, src.height))
    val m = Matrix().apply { postRotate(rotation.toFloat()); postScale(scale, scale) }
    val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
    return Photo(out.toByteArray(), Bitmap.createScaledBitmap(bmp, 240, 240 * bmp.height / maxOf(1, bmp.width), true))
}

private fun euros(v: Double?) = v?.let { if (it % 1.0 == 0.0) "${it.toInt()} €" else "%.2f €".format(Locale.FRANCE, it) } ?: "—"

private fun copy(context: Context, label: String, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copié", Toast.LENGTH_SHORT).show()
}

@Composable
private fun App() {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val history = remember { History(context) }
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(if (settings.apiKey.isNullOrBlank()) Screen.SETTINGS else Screen.SCAN) }
    val photos = remember { mutableStateListOf<Photo>() }
    var price by remember { mutableStateOf("") }
    var condition by remember { mutableStateOf("Bon état") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<HistoryEntry?>(null) }

    fun analyze() {
        val key = settings.apiKey
        if (key.isNullOrBlank()) { screen = Screen.SETTINGS; return }
        busy = true; error = null
        val purchase = price.replace(',', '.').toDoubleOrNull()
        scope.launch {
            try {
                val report = Analyzer(key, settings.model).analyze(ScanInput(photos.map { it.jpeg }, purchase, condition, note))
                result = withContext(Dispatchers.IO) { history.add(report, photos.firstOrNull()?.jpeg, purchase, condition) }
                photos.clear(); price = ""; note = ""
                screen = Screen.RESULT
            } catch (e: AnalysisException) {
                error = e.message
            } catch (e: Exception) {
                error = "Erreur inattendue : ${e.message}"
            } finally { busy = false }
        }
    }

    BackHandler(enabled = screen != Screen.SCAN) { screen = Screen.SCAN }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (screen) {
            Screen.SCAN -> ScanScreen(
                photos = photos, price = price, onPrice = { price = it }, condition = condition, onCondition = { condition = it },
                note = note, onNote = { note = it }, busy = busy, error = error, onAnalyze = ::analyze,
                onHistory = { screen = Screen.HISTORY }, onSettings = { screen = Screen.SETTINGS },
            )
            Screen.RESULT -> result?.let { ResultScreen(it) { screen = Screen.SCAN } }
            Screen.HISTORY -> HistoryScreen(history, onOpen = { result = it; screen = Screen.RESULT }, onBack = { screen = Screen.SCAN })
            Screen.SETTINGS -> SettingsScreen(settings) { screen = Screen.SCAN }
        }
    }
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun ScanScreen(
    photos: MutableList<Photo>, price: String, onPrice: (String) -> Unit, condition: String, onCondition: (String) -> Unit,
    note: String, onNote: (String) -> Unit, busy: Boolean, error: String?, onAnalyze: () -> Unit,
    onHistory: () -> Unit, onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    var hasCamera by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) askCamera.launch(Manifest.permission.CAMERA) }
    val previewView = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var backIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var lensId by remember { mutableStateOf<String?>(null) }
    var cameraMessage by remember { mutableStateOf<String?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val photo = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { toJpeg(it) } }.getOrNull()
            }
            if (photo != null && photos.size < 3) photos.add(photo)
        }
    }

    // Lists back lenses, skipping the ones that already failed on this phone (same idea as Caméra Perso).
    LaunchedEffect(hasCamera) {
        if (!hasCamera) return@LaunchedEffect
        val provider = ProcessCameraProvider.awaitInstance(context)
        val broken = prefs.getStringSet("broken", emptySet())!!
        backIds = provider.availableCameraInfos
            .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            .map { Camera2CameraInfo.from(it).cameraId }
        lensId = prefs.getString("lens", null)?.takeIf { it in backIds && it !in broken } ?: backIds.firstOrNull { it !in broken } ?: backIds.firstOrNull()
    }

    LaunchedEffect(lensId) {
        val id = lensId ?: return@LaunchedEffect
        val provider = ProcessCameraProvider.awaitInstance(context)
        provider.unbindAll()
        try {
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val selector = CameraSelector.Builder().addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == id } }.build()
            val cam = provider.bindToLifecycle(owner, selector, preview, ic)
            capture = ic
            prefs.edit().putString("lens", id).apply()
            cam.cameraInfo.cameraState.observe(owner) { state ->
                if (state.error != null && lensId == id) {
                    val broken = prefs.getStringSet("broken", emptySet())!! + id
                    prefs.edit().putStringSet("broken", broken).apply()
                    backIds.firstOrNull { it !in broken }?.let { lensId = it; cameraMessage = "Objectif indisponible : passage à un autre." }
                }
            }
        } catch (e: Exception) {
            cameraMessage = "Caméra indisponible : ${e.message}. Utilise la galerie."
        }
    }

    fun takePhoto() {
        val ic = capture ?: return
        ic.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val rotation = image.imageInfo.rotationDegrees
                val bmp = image.toBitmap()
                image.close()
                scope.launch {
                    val photo = withContext(Dispatchers.Default) { toJpeg(bmp, rotation) }
                    if (photos.size < 3) photos.add(photo)
                }
            }
            override fun onError(exception: ImageCaptureException) { cameraMessage = "Échec de la photo, réessaie ou utilise la galerie." }
        })
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Revente Scan", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Vinted · Leboncoin · Reprise magasin", color = Muted, fontSize = 13.sp)
            }
            IconButton(onClick = onHistory) { Icon(Icons.Rounded.History, "Historique", tint = Color.White) }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Réglages", tint = Color.White) }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(24.dp)).background(Color.Black)) {
            if (hasCamera) AndroidView({ previewView }, Modifier.fillMaxSize())
            else Text("Autorise la caméra ou utilise la galerie.", color = Muted, modifier = Modifier.align(Alignment.Center))
            Row(Modifier.align(Alignment.BottomCenter).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0x88000000))) {
                    Icon(Icons.Rounded.PhotoLibrary, "Galerie", tint = Color.White)
                }
                Spacer(Modifier.width(24.dp))
                Box(Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp).clip(CircleShape)
                    .background(if (photos.size < 3) Color.White else Color.Gray).clickable(enabled = photos.size < 3 && !busy) { takePhoto() })
                Spacer(Modifier.width(24.dp))
                Text("${photos.size}/3", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
            }
            if (backIds.size > 1) Row(Modifier.align(Alignment.TopStart).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                backIds.forEachIndexed { i, id ->
                    Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(CircleShape).background(if (id == lensId) Violet else Color(0x88000000)).clickable { lensId = id }.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
            cameraMessage?.let { Text(it, color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 44.dp).background(Color(0xAA000000)).padding(6.dp)) }
        }
        if (photos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                photos.forEachIndexed { i, p ->
                    Box {
                        Image(p.thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)))
                        Icon(Icons.Rounded.Close, "Retirer", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(Color(0xAA000000)).clickable { photos.removeAt(i) })
                    }
                }
            }
            Text("Astuce : ajoute une photo de l'étiquette ou du numéro de modèle pour une identification exacte.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(price, { onPrice(it.filter { c -> c.isDigit() || c == ',' || c == '.' }) }, Modifier.fillMaxWidth(),
            label = { Text("Prix d'achat demandé (facultatif)") }, suffix = { Text("€") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Spacer(Modifier.height(10.dp))
        Text("État", color = Muted, fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Neuf avec étiquette", "Très bon état", "Bon état", "Satisfaisant", "Pour pièces").forEach { c ->
                Text(c, color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .background(if (c == condition) Violet else Card).clickable { onCondition(c) }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(note, onNote, Modifier.fillMaxWidth(), label = { Text("Précisions (facultatif) : taille, défauts, accessoires…") })
        error?.let { Text(it, color = Danger, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(14.dp))
        Button(onClick = onAnalyze, enabled = photos.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
            if (busy) { CircularProgressIndicator(Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Recherche des prix… (30-90 s)") }
            else Text("Estimer la revente", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(Card).padding(16.dp)) {
        Text(title.uppercase(), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

private fun levelColor(level: String) = when (level.lowercase()) { "forte", "haute" -> Accent; "faible" -> Danger; else -> Warn }

@Composable
private fun Pill(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 4.dp))
}

@Composable
private fun ResultScreen(entry: HistoryEntry, onBack: () -> Unit) {
    val context = LocalContext.current
    val r = entry.report ?: return
    val photo = remember(entry.photo) { entry.photo?.let { BitmapFactory.decodeFile(it) } }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text("Estimation", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            photo?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp))) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(r.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(listOfNotNull(r.brand, r.model, r.category.ifBlank { null }).joinToString(" · "), color = Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Pill("Identification ${r.identificationConfidence}", levelColor(r.identificationConfidence))
                    Pill("Fiabilité prix ${r.reliability}", levelColor(r.reliability))
                }
            }
        }

        Section("Meilleure option") {
            Text(r.bestPlatform, color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(r.bestReason, color = Color.White, fontSize = 14.sp)
        }

        val best = r.platforms.mapNotNull { it.suggested }.maxOrNull()
        entry.purchasePrice?.let { buy ->
            Section("Rentabilité (achat ${euros(buy)})") {
                r.platforms.forEach { p ->
                    val margin = p.suggested?.let { it - buy }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(p.name, color = Color.White, modifier = Modifier.weight(1f))
                        Text(margin?.let { (if (it >= 0) "+" else "") + euros(it) } ?: "—", color = when { margin == null -> Muted; margin >= 0 -> Accent; else -> Danger }, fontWeight = FontWeight.Bold)
                    }
                }
                r.maxPurchasePrice?.let {
                    Text("Prix d'achat max conseillé : ${euros(it)}", color = if (buy <= it) Accent else Danger, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
            }
        } ?: r.maxPurchasePrice?.let { Section("Achat") { Text("Ne pas payer plus de ${euros(it)} pour garder une marge.", color = Color.White) } }

        Section("Prix par plateforme") {
            r.platforms.forEach { p ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(euros(p.suggested), color = if (p.suggested != null && p.suggested == best) Accent else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${euros(p.min)} – ${euros(p.max)}", color = Muted, fontSize = 13.sp)
                        p.listingsFound?.let { Text("· $it annonces", color = Muted, fontSize = 13.sp) }
                        if (p.estimated) Pill("estimation", Warn)
                    }
                    if (p.comment.isNotBlank()) Text(p.comment, color = Muted, fontSize = 12.sp)
                }
            }
        }

        Section("Demande") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(r.demandLevel.replaceFirstChar { it.uppercase() }, levelColor(r.demandLevel))
                Spacer(Modifier.width(8.dp))
                Text(r.saleDelay, color = Color.White, fontSize = 14.sp)
            }
            Text(r.demandExplanation, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }

        Section("Annonce prête à publier") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.listingTitle, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { copy(context, "Titre", r.listingTitle) }) { Icon(Icons.Rounded.ContentCopy, "Copier le titre", tint = Muted) }
            }
            Text(r.listingDescription, color = Color.White, fontSize = 14.sp)
            if (r.keywords.isNotEmpty()) Text(r.keywords.joinToString(" ") { "#" + it.replace(" ", "") }, color = Violet, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            TextButton(onClick = { copy(context, "Annonce", r.listingTitle + "\n\n" + r.listingDescription) }) { Text("Copier l'annonce complète") }
        }

        if (r.tips.isNotEmpty()) Section("Conseils") { r.tips.forEach { Text("• $it", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp)) } }

        if (r.sources.isNotEmpty()) Section("Sources consultées") {
            r.sources.forEach { s ->
                Text(s.title.ifBlank { s.url }, color = Violet, fontSize = 13.sp, modifier = Modifier.padding(vertical = 3.dp).clickable {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
                })
            }
        }
        Text("Estimation basée sur les annonces trouvées en ligne au moment du scan : vérifie toujours avant d'acheter.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 16.dp))
    }
}

@Composable
private fun HistoryScreen(history: History, onOpen: (HistoryEntry) -> Unit, onBack: () -> Unit) {
    var items by remember { mutableStateOf(history.all()) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text("Historique", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        if (items.isEmpty()) Text("Aucun scan pour l'instant.", color = Muted, modifier = Modifier.padding(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.id }) { e ->
                val r = e.report
                val thumb = remember(e.photo) { e.photo?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 4 }) } }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).clickable { onOpen(e) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r?.name ?: "Scan", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("${r?.bestPlatform ?: ""} · ${euros(r?.platforms?.mapNotNull { it.suggested }?.maxOrNull())}", color = Accent, fontSize = 13.sp)
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.date)), color = Muted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { history.delete(e.id); items = history.all() }) { Icon(Icons.Rounded.Delete, "Supprimer", tint = Muted) }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(settings: Settings, onDone: () -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf(settings.apiKey.orEmpty()) }
    var model by remember { mutableStateOf(settings.model) }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Réglages", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Section("Clé API Anthropic") {
            Text("Crée une clé sur console.anthropic.com (Settings → API keys) et ajoute un peu de crédit. Elle reste chiffrée sur ce téléphone.", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("sk-ant-…") }, visualTransformation = PasswordVisualTransformation())
            TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.anthropic.com/settings/keys"))) } }) { Text("Ouvrir la console Anthropic") }
        }
        Section("Modèle d'IA") {
            Settings.MODELS.forEach { (id, label) ->
                Row(Modifier.fillMaxWidth().clickable { model = id }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = model == id, onClick = { model = id })
                    Text(label, color = Color.White, fontSize = 14.sp)
                }
            }
            Text("Chaque scan lance quelques recherches web (≈1 centime chacune) en plus de l'analyse.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { settings.apiKey = key.ifBlank { null }; settings.model = model; onDone() }, enabled = key.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
            Text("Enregistrer", fontWeight = FontWeight.Bold)
        }
    }
}

package com.lypix66.smartremoteai.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lypix66.smartremoteai.connection.ConnectionState
import com.lypix66.smartremoteai.connection.ImeField
import com.lypix66.smartremoteai.connection.VolumeInfo
import com.lypix66.smartremoteai.core.RemoteError
import com.lypix66.smartremoteai.data.Settings
import com.lypix66.smartremoteai.protocol.KeyCode
import com.lypix66.smartremoteai.protocol.RemoteProtocol
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.ui.RemoteViewModel
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.IconKey
import com.lypix66.smartremoteai.ui.components.PrimaryButton
import com.lypix66.smartremoteai.ui.components.RemoteKey
import com.lypix66.smartremoteai.ui.components.SecondaryButton
import com.lypix66.smartremoteai.ui.components.StatusDot
import com.lypix66.smartremoteai.ui.components.rememberHaptic
import com.lypix66.smartremoteai.ui.theme.Palette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class Tab(val label: String, val icon: ImageVector) {
    REMOTE("Télécommande", Icons.Rounded.Gamepad), TOUCHPAD("Touchpad", Icons.Rounded.TouchApp), KEYBOARD("Clavier", Icons.Rounded.Keyboard)
}

@Composable
fun RemoteScreen(onDevices: () -> Unit, onSettings: () -> Unit, onDiagnostics: () -> Unit, onRepair: (host: String, name: String, protocol: Protocol) -> Unit) {
    val vm: RemoteViewModel = viewModel()
    val state by vm.state.collectAsState()
    val volume by vm.volume.collectAsState()
    val ime by vm.ime.collectAsState()
    val settings by vm.settings.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.REMOTE) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.errors.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }
    // Jump to the keyboard when the TV opens a text field.
    LaunchedEffect(ime != null) { if (ime != null && tab == Tab.REMOTE) tab = Tab.KEYBOARD }

    val connected = state as? ConnectionState.Connected
    val enabled = connected != null

    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 18.dp)) {
            TopBar(state, onDevices, onSettings)
            StatusBanner(state, onRetry = vm::reconnect, onDiagnostics = onDiagnostics, onRepair = onRepair, onDevices = onDevices)
            Spacer(Modifier.height(8.dp))
            AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                when (t) {
                    Tab.REMOTE -> RemotePad(enabled, connected, volume, vm::key, vm::link)
                    Tab.TOUCHPAD -> Touchpad(enabled, settings, vm::key)
                    Tab.KEYBOARD -> KeyboardPanel(enabled, connected, ime, vm::text, vm::key)
                }
            }
            TabBar(tab) { tab = it }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp))
    }
}

@Composable
private fun TopBar(state: ConnectionState, onDevices: () -> Unit, onSettings: () -> Unit) {
    val (name, label, color) = when (state) {
        ConnectionState.Idle -> Triple("SmartRemote AI", "Non connecté", Palette.TextLow)
        is ConnectionState.Connecting -> Triple(state.tv.name, if (state.attempt > 1) "Reconnexion (essai ${state.attempt})…" else "Connexion…", Palette.Warning)
        is ConnectionState.Connected -> Triple(state.tv.name, (if (state.poweredOn) "Connecté" else "Connecté · TV en veille") + " · " + state.tv.protocol.label, Palette.Success)
        is ConnectionState.Failed -> Triple(state.tv.name, "Déconnecté", Palette.Danger)
    }
    val dot by animateColorAsState(color, label = "status")
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onDevices)) {
            Text(name, style = MaterialTheme.typography.titleLarge, color = Palette.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(dot, pulsing = state is ConnectionState.Connecting)
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow)
            }
        }
        IconButton(onClick = onDevices) { Icon(Icons.Rounded.Tv, "Appareils", tint = Palette.TextHigh) }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Paramètres", tint = Palette.TextHigh) }
    }
}

@Composable
private fun StatusBanner(state: ConnectionState, onRetry: () -> Unit, onDiagnostics: () -> Unit, onRepair: (String, String, Protocol) -> Unit, onDevices: () -> Unit) {
    when (state) {
        is ConnectionState.Failed -> GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text(state.error.message ?: "Erreur", color = Palette.TextHigh, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.tv.protocol.needsPairing && (state.error is RemoteError.NotPaired || state.error is RemoteError.CertificateChanged))
                        SecondaryButton("Ré-appairer", Modifier.weight(1f)) { onRepair(state.tv.host, state.tv.name, state.tv.protocol) }
                    else SecondaryButton("Réessayer", Modifier.weight(1f), onClick = onRetry)
                    SecondaryButton("Diagnostic", Modifier.weight(1f), onClick = onDiagnostics)
                }
            }
        }
        is ConnectionState.Connecting -> (state.hint ?: state.lastError?.message)?.let {
            GlassCard(Modifier.fillMaxWidth()) { Text(it, color = if (state.hint != null) Palette.Glow else Palette.Warning, style = MaterialTheme.typography.bodyMedium) }
        }
        ConnectionState.Idle -> GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text("Aucune TV connectée.", color = Palette.TextHigh)
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Choisir une TV", Modifier.fillMaxWidth(), onClick = onDevices)
            }
        }
        is ConnectionState.Connected -> Unit
    }
}

@Composable
private fun RemotePad(enabled: Boolean, connected: ConnectionState.Connected?, volume: VolumeInfo?, key: (Int, Int) -> Unit, link: (String) -> Unit) {
    val k: (Int) -> Unit = { key(it, RemoteProtocol.DIRECTION_SHORT) }
    val powerOk = connected?.supports(RemoteProtocol.FEATURE_POWER) ?: false
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconKey(Icons.Rounded.PowerSettingsNew, "Marche/Veille", Modifier.weight(1f).height(54.dp), enabled && powerOk, tint = Palette.Danger) { k(KeyCode.POWER) }
            IconKey(Icons.Rounded.Search, "Recherche", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.SEARCH) }
            IconKey(Icons.Rounded.Settings, "Réglages TV", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.SETTINGS) }
        }
        Spacer(Modifier.height(18.dp))
        DPad(enabled, k)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", Modifier.weight(1f).height(58.dp), enabled) { k(KeyCode.BACK) }
            IconKey(Icons.Rounded.Home, "Accueil", Modifier.weight(1f).height(58.dp), enabled) { k(KeyCode.HOME) }
            IconKey(Icons.Rounded.Menu, "Menu", Modifier.weight(1f).height(58.dp), enabled) { k(KeyCode.MENU) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconKey(Icons.Rounded.FastRewind, "Retour rapide", Modifier.weight(1f).height(58.dp), enabled, repeat = true) { k(KeyCode.MEDIA_REWIND) }
            IconKey(Icons.Rounded.PlayArrow, "Lecture/Pause", Modifier.weight(1f).height(58.dp), enabled, tint = Palette.Glow) { k(KeyCode.MEDIA_PLAY_PAUSE) }
            IconKey(Icons.Rounded.FastForward, "Avance rapide", Modifier.weight(1f).height(58.dp), enabled, repeat = true) { k(KeyCode.MEDIA_FAST_FORWARD) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconKey(Icons.AutoMirrored.Rounded.VolumeDown, "Volume -", Modifier.weight(1f).height(58.dp), enabled, repeat = true) { k(KeyCode.VOLUME_DOWN) }
            IconKey(Icons.AutoMirrored.Rounded.VolumeOff, "Muet", Modifier.weight(1f).height(58.dp), enabled, tint = if (volume?.muted == true) Palette.Warning else Palette.TextHigh) { k(KeyCode.VOLUME_MUTE) }
            IconKey(Icons.AutoMirrored.Rounded.VolumeUp, "Volume +", Modifier.weight(1f).height(58.dp), enabled, repeat = true) { k(KeyCode.VOLUME_UP) }
        }
        volume?.takeIf { it.max > 0 }?.let { v ->
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.Stroke)) {
                Box(Modifier.fillMaxWidth(v.level / v.max.toFloat()).height(6.dp).clip(CircleShape).background(Palette.violetGradient))
            }
            Text(if (v.muted) "Muet" else "Volume ${v.level}/${v.max}", color = Palette.TextLow, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        }
        val linksOk = enabled && (connected?.supports(RemoteProtocol.FEATURE_APP_LINK) ?: false)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppChip("YouTube", Color(0xFFFF3B3B), linksOk, Modifier.weight(1f)) { link("https://www.youtube.com") }
            AppChip("Netflix", Color(0xFFE50914), linksOk, Modifier.weight(1f)) { link("https://www.netflix.com") }
            AppChip("Prime", Color(0xFF00A8E1), linksOk, Modifier.weight(1f)) { link("https://app.primevideo.com") }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AppChip(label: String, color: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    RemoteKey(modifier.height(46.dp), enabled, shape = RoundedCornerShape(14.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
            Text(label, color = Palette.TextHigh, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DPad(enabled: Boolean, k: (Int) -> Unit) {
    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(Palette.Violet.copy(alpha = 0.35f), Color.Transparent)), radius = size.minDimension / 2)
            drawCircle(Brush.verticalGradient(listOf(Palette.SurfaceHigh, Palette.Surface)), radius = size.minDimension / 2.25f)
            drawCircle(Palette.Stroke, radius = size.minDimension / 2.25f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
        val arrow = Modifier.size(70.dp)
        val transparent = Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
        RemoteKey(arrow.align(Alignment.TopCenter).padding(top = 8.dp), enabled, repeat = true, shape = CircleShape, background = transparent, onClick = { k(KeyCode.DPAD_UP) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Haut", tint = Palette.TextHigh, modifier = Modifier.size(38.dp)) }
        RemoteKey(arrow.align(Alignment.BottomCenter).padding(bottom = 8.dp), enabled, repeat = true, shape = CircleShape, background = transparent, onClick = { k(KeyCode.DPAD_DOWN) }) { Icon(Icons.Rounded.KeyboardArrowDown, "Bas", tint = Palette.TextHigh, modifier = Modifier.size(38.dp)) }
        RemoteKey(arrow.align(Alignment.CenterStart).padding(start = 8.dp), enabled, repeat = true, shape = CircleShape, background = transparent, onClick = { k(KeyCode.DPAD_LEFT) }) { Icon(Icons.Rounded.KeyboardArrowLeft, "Gauche", tint = Palette.TextHigh, modifier = Modifier.size(38.dp)) }
        RemoteKey(arrow.align(Alignment.CenterEnd).padding(end = 8.dp), enabled, repeat = true, shape = CircleShape, background = transparent, onClick = { k(KeyCode.DPAD_RIGHT) }) { Icon(Icons.Rounded.KeyboardArrowRight, "Droite", tint = Palette.TextHigh, modifier = Modifier.size(38.dp)) }
        RemoteKey(Modifier.size(96.dp), enabled, shape = CircleShape, background = Palette.violetGradient, onClick = { k(KeyCode.DPAD_CENTER) }) {
            Text("OK", color = Color.White, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/**
 * Gesture pad. The Android TV Remote protocol has no pointer: swipes are translated to D-pad steps.
 * Tap = OK, double tap = configurable, long press = Back.
 */
@Composable
private fun Touchpad(enabled: Boolean, settings: Settings, key: (Int, Int) -> Unit) {
    val k: (Int) -> Unit = { key(it, RemoteProtocol.DIRECTION_SHORT) }
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val current by rememberUpdatedState(settings)
    var trail by remember { mutableStateOf<Offset?>(null) }
    var pendingTap by remember { mutableStateOf<Job?>(null) }
    var lastTap by remember { mutableStateOf(0L) }

    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(Palette.SurfaceHigh, Palette.Night)))
                .border(1.dp, Palette.Stroke, RoundedCornerShape(28.dp))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = System.currentTimeMillis()
                        trail = down.position
                        val step = with(density) { 48.dp.toPx() } / current.touchSensitivity
                        var accX = 0f; var accY = 0f; var total = 0f; var moved = false
                        var longPressDone = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            val d = change.positionChange()
                            change.consume()
                            trail = change.position
                            accX += d.x; accY += d.y; total += abs(d.x) + abs(d.y)
                            if (total > step / 3) moved = true
                            while (abs(accX) >= step || abs(accY) >= step) {
                                if (abs(accX) > abs(accY)) {
                                    k(if (accX > 0) KeyCode.DPAD_RIGHT else KeyCode.DPAD_LEFT); accX -= step * kotlin.math.sign(accX)
                                } else {
                                    k(if (accY > 0) KeyCode.DPAD_DOWN else KeyCode.DPAD_UP); accY -= step * kotlin.math.sign(accY)
                                }
                                haptic()
                            }
                            if (!moved && !longPressDone && System.currentTimeMillis() - start > 600) {
                                longPressDone = true; haptic(); k(KeyCode.BACK)
                            }
                        }
                        trail = null
                        if (!moved && !longPressDone) {
                            val now = System.currentTimeMillis()
                            val double = current.doubleTap.keyCode
                            if (double == null) { haptic(); k(KeyCode.DPAD_CENTER) }
                            else if (now - lastTap < 300 && pendingTap?.isActive == true) {
                                pendingTap?.cancel(); haptic(); k(double); lastTap = 0L
                            } else {
                                lastTap = now
                                pendingTap = scope.launch { delay(300); haptic(); k(KeyCode.DPAD_CENTER) }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                trail?.let { drawCircle(Brush.radialGradient(listOf(Palette.Glow.copy(alpha = 0.55f), Color.Transparent), center = it, radius = 90f), radius = 90f, center = it) }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.TouchApp, null, tint = Palette.TextLow, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text("Glisse pour naviguer · Touche pour OK", color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                Text("Double tap : ${settings.doubleTap.label} · Appui long : Retour", color = Palette.TextLow, style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.BACK) }
            IconKey(Icons.Rounded.Home, "Accueil", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.HOME) }
            IconKey(Icons.Rounded.PlayArrow, "Lecture/Pause", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.MEDIA_PLAY_PAUSE) }
        }
    }
}

@Composable
private fun KeyboardPanel(enabled: Boolean, connected: ConnectionState.Connected?, ime: ImeField?, sendText: (String) -> Unit, key: (Int, Int) -> Unit) {
    val k: (Int) -> Unit = { key(it, RemoteProtocol.DIRECTION_SHORT) }
    var text by rememberSaveable { mutableStateOf("") }
    val imeSupported = connected?.supports(RemoteProtocol.FEATURE_IME) ?: true
    // Only Android TV Remote reports the focused text field; other protocols type straight into the TV.
    val direct = connected != null && connected.tv.protocol != Protocol.ANDROID_TV
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column {
                val (title, color) = when {
                    !imeSupported -> "Cette TV n'annonce pas la saisie de texte." to Palette.Danger
                    direct -> "Saisie directe (${connected!!.tv.protocol.label})" to Palette.Success
                    ime != null -> "Champ actif sur la TV${ime.label?.let { " : $it" }.orEmpty()}" to Palette.Success
                    else -> "Aucun champ de texte actif" to Palette.Warning
                }
                Text(title, color = color, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (direct) "Sélectionne d'abord un champ de recherche sur la TV, puis envoie le texte : il est tapé caractère par caractère."
                    else if (ime != null) "Contenu actuel : « ${ime.text} »"
                    else "Sur la TV, sélectionne une barre de recherche (YouTube, Google TV, navigateur…). Certaines applis comme Netflix utilisent leur propre clavier à l'écran : utilise alors les flèches.",
                    color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("Texte à envoyer") }, singleLine = true, enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (text.isNotEmpty()) sendText(text) }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.Glow, unfocusedBorderColor = Palette.Stroke),
        )
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Envoyer à la TV", Modifier.fillMaxWidth(), enabled = enabled && text.isNotEmpty() && (ime != null || direct), icon = Icons.AutoMirrored.Rounded.Send) { sendText(text) }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconKey(Icons.Rounded.Backspace, "Effacer", Modifier.weight(1f).height(54.dp), enabled, repeat = true) { k(KeyCode.DEL) }
            IconKey(Icons.AutoMirrored.Rounded.KeyboardReturn, "Entrée", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.ENTER) }
            IconKey(Icons.Rounded.Search, "Recherche", Modifier.weight(1f).height(54.dp), enabled) { k(KeyCode.SEARCH) }
        }
        Spacer(Modifier.height(12.dp))
        SecondaryButton("Vider le champ local", Modifier.fillMaxWidth()) { text = "" }
    }
}

@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val haptic = rememberHaptic()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(22.dp)).background(Palette.Surface).border(1.dp, Palette.Stroke, RoundedCornerShape(22.dp)).padding(6.dp),
    ) {
        Tab.entries.forEach { t ->
            val active = t == selected
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .background(if (active) Palette.violetGradient else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { haptic(); onSelect(t) }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, null, tint = if (active) Color.White else Palette.TextLow, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t.label, color = if (active) Color.White else Palette.TextLow, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

package com.lypix66.smartremoteai.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lypix66.smartremoteai.discovery.Compatibility
import com.lypix66.smartremoteai.discovery.DiscoveredTv
import com.lypix66.smartremoteai.discovery.DiscoverySource
import com.lypix66.smartremoteai.discovery.ProtocolOption
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.ui.DiscoveryViewModel
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.SecondaryButton
import com.lypix66.smartremoteai.ui.components.SectionTitle
import com.lypix66.smartremoteai.ui.theme.Palette

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Palette.TextHigh) }
        else Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Palette.TextHigh, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun DiscoveryScreen(onBack: (() -> Unit)?, onPair: (host: String, name: String, protocol: Protocol) -> Unit, onOpenRemote: () -> Unit, onDiagnostics: () -> Unit, onBluetooth: () -> Unit) {
    val vm: DiscoveryViewModel = viewModel()
    val found by vm.found.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val message by vm.message.collectAsState()
    var showManual by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<DiscoveredTv?>(null) }
    val use: (DiscoveredTv, ProtocolOption) -> Unit = { tv, option ->
        if (option.protocol.needsPairing) onPair(tv.host, tv.name, option.protocol)
        else { vm.useProtocol(tv, option); onOpenRemote() }
    }

    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
            ScreenHeader("Mes télévisions", onBack) {
                IconButton(onClick = onDiagnostics) { Icon(Icons.Rounded.NetworkCheck, "Diagnostic", tint = Palette.Glow) }
            }
            Radar(scanning)
            Text(
                if (scanning) "Recherche sur le réseau Wi-Fi…" else "${found.size} appareil(s) trouvé(s)",
                style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow, modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            message?.let {
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.fillMaxWidth()) { Text(it, color = Palette.Warning, style = MaterialTheme.typography.bodyMedium) }
            }
            SectionTitle("Appareils détectés")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(found, key = { it.host }) { tv ->
                    DiscoveredRow(tv, onRemove = { vm.remove(tv) }) {
                        if (tv.compatibility is Compatibility.NotCompatible) { vm.retry(tv); return@DiscoveredRow }
                        val compat = tv.compatibility as? Compatibility.Compatible ?: return@DiscoveredRow
                        when {
                            tv.savedId != null -> { vm.connectSaved(tv.savedId); onOpenRemote() }
                            compat.options.size == 1 -> use(tv, compat.options.first())
                            else -> choosing = tv
                        }
                    }
                }
                if (found.isEmpty() && !scanning) item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Aucune TV trouvée. Vérifie que la TV est allumée et sur le même Wi-Fi, puis relance la recherche — ou ajoute-la avec son adresse IP (TV : Paramètres → Réseau et Internet → ton Wi-Fi).", color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Relancer", Modifier.weight(1f), Icons.Rounded.Refresh) { vm.scan() }
                SecondaryButton("Adresse IP", Modifier.weight(1f), Icons.Rounded.Add) { showManual = true }
            }
            SecondaryButton("Mode Bluetooth (sans Wi-Fi)", Modifier.fillMaxWidth().padding(bottom = 14.dp), Icons.Rounded.Bluetooth, onBluetooth)
        }
    }

    choosing?.let { tv ->
        val options = (tv.compatibility as? Compatibility.Compatible)?.options.orEmpty()
        AlertDialog(
            onDismissRequest = { choosing = null }, containerColor = Palette.SurfaceHigh,
            title = { Text("Comment piloter ${tv.name} ?") },
            text = {
                Column {
                    options.forEach { o ->
                        SecondaryButton(o.protocol.label, Modifier.fillMaxWidth().padding(vertical = 4.dp)) { choosing = null; use(tv, o) }
                    }
                    Text("Fire TV et Android TV Remote sont les plus complets (code affiché sur la TV). ADB demande une autorisation sur la TV.", color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = { choosing = null }) { Text("Annuler") } },
        )
    }

    if (showManual) {
        var ip by remember { mutableStateOf("192.168.") }
        AlertDialog(
            onDismissRequest = { showManual = false },
            containerColor = Palette.SurfaceHigh,
            title = { Text("Ajouter par adresse IP") },
            text = {
                Column {
                    Text("Sur la TV : Paramètres → Réseau et Internet → nom du Wi-Fi → adresse IP.", color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(ip, { ip = it.filter { c -> c.isDigit() || c == '.' } }, singleLine = true, label = { Text("Adresse IP") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = { TextButton(onClick = { if (vm.addManual(ip)) showManual = false }) { Text("Vérifier") } },
            dismissButton = { TextButton(onClick = { showManual = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Radar(active: Boolean) {
    val t = rememberInfiniteTransition(label = "radar")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(130.dp)) {
            val r = size.minDimension / 2
            if (active) for (i in 0..2) {
                val f = (p + i / 3f) % 1f
                drawCircle(Palette.Glow.copy(alpha = (1f - f) * 0.6f), radius = r * f, style = Stroke(2.dp.toPx()))
            }
            drawCircle(Palette.Stroke, radius = r, style = Stroke(1.dp.toPx()))
        }
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(Palette.violetGradient), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Tv, null, tint = Palette.TextHigh)
        }
    }
}

@Composable
private fun DiscoveredRow(tv: DiscoveredTv, onRemove: () -> Unit, onClick: () -> Unit) {
    val compat = tv.compatibility
    val usable = compat is Compatibility.Compatible
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.Surface)
            .clickable(enabled = compat != Compatibility.Checking, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tv, null, tint = if (usable) Palette.Glow else Palette.TextLow, modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(tv.name, style = MaterialTheme.typography.titleMedium, color = Palette.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${tv.host} · ${tv.sources.joinToString { it.label }}", style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (text, color) = when (compat) {
                Compatibility.Checking -> "Vérification de la compatibilité…" to Palette.TextLow
                is Compatibility.Compatible -> {
                    val via = compat.options.joinToString { it.protocol.label }
                    (if (tv.savedId != null) "Compatible ($via) · enregistrée — toucher pour connecter" else "Compatible ($via) · toucher pour utiliser") to Palette.Success
                }
                is Compatibility.NotCompatible -> (compat.reason + " Toucher pour réessayer.") to Palette.Danger
            }
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
        }
        when (compat) {
            Compatibility.Checking -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Palette.Glow)
            is Compatibility.Compatible -> Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Success)
            is Compatibility.NotCompatible ->
                if (DiscoverySource.MANUAL in tv.sources) IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Retirer cette adresse", tint = Palette.TextLow) }
                else Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Danger)
        }
    }
}

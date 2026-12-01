package com.lypix66.smartremoteai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lypix66.smartremoteai.BuildConfig
import com.lypix66.smartremoteai.connection.ConnectionState
import com.lypix66.smartremoteai.data.DoubleTapAction
import com.lypix66.smartremoteai.devices.SavedTv
import com.lypix66.smartremoteai.diagnostics.CheckStatus
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.ui.DevicesViewModel
import com.lypix66.smartremoteai.ui.DiagnosticsViewModel
import com.lypix66.smartremoteai.ui.SettingsViewModel
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.PrimaryButton
import com.lypix66.smartremoteai.ui.components.SecondaryButton
import com.lypix66.smartremoteai.ui.components.SectionTitle
import com.lypix66.smartremoteai.ui.components.StatusDot
import com.lypix66.smartremoteai.ui.theme.Palette
import java.text.DateFormat
import java.util.Date

@Composable
fun DevicesScreen(onBack: () -> Unit, onAdd: () -> Unit, onOpenRemote: () -> Unit, onRepair: (String, String, Protocol) -> Unit) {
    val vm: DevicesViewModel = viewModel()
    val devices by vm.devices.collectAsState()
    val state by vm.state.collectAsState()
    var renaming by remember { mutableStateOf<SavedTv?>(null) }
    var deleting by remember { mutableStateOf<SavedTv?>(null) }

    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
            ScreenHeader("Appareils", onBack)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(devices, key = { it.id }) { tv ->
                    val (label, color) = when (val s = state) {
                        is ConnectionState.Connected -> if (s.tv.id == tv.id) "Connectée" to Palette.Success else "Hors ligne" to Palette.TextLow
                        is ConnectionState.Connecting -> if (s.tv.id == tv.id) "Connexion…" to Palette.Warning else "Hors ligne" to Palette.TextLow
                        is ConnectionState.Failed -> if (s.tv.id == tv.id) (s.error.message ?: "Erreur") to Palette.Danger else "Hors ligne" to Palette.TextLow
                        ConnectionState.Idle -> "Hors ligne" to Palette.TextLow
                    }
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Tv, null, tint = Palette.Glow, modifier = Modifier.size(30.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tv.name, style = MaterialTheme.typography.titleMedium, color = Palette.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tv.protocol.label + " · " + tv.host + (if (tv.lastConnected > 0) " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(tv.lastConnected)) else ""), style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow)
                                }
                                IconButton(onClick = { renaming = tv }) { Icon(Icons.Rounded.Edit, "Renommer", tint = Palette.TextLow) }
                                IconButton(onClick = { deleting = tv }) { Icon(Icons.Rounded.Delete, "Supprimer", tint = Palette.Danger) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                                StatusDot(color); Spacer(Modifier.width(8.dp))
                                Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SecondaryButton("Se connecter", Modifier.weight(1f)) { vm.connect(tv); onOpenRemote() }
                                if (tv.protocol.needsPairing) SecondaryButton("Ré-appairer", Modifier.weight(1f)) { onRepair(tv.host, tv.name, tv.protocol) }
                            }
                        }
                    }
                }
                if (devices.isEmpty()) item {
                    Text("Aucune TV enregistrée.", color = Palette.TextLow, modifier = Modifier.padding(16.dp))
                }
            }
            PrimaryButton("Ajouter une TV", Modifier.fillMaxWidth().padding(vertical = 14.dp), icon = Icons.Rounded.Add, onClick = onAdd)
        }
    }

    renaming?.let { tv ->
        var name by remember(tv.id) { mutableStateOf(tv.name) }
        AlertDialog(
            onDismissRequest = { renaming = null }, containerColor = Palette.SurfaceHigh,
            title = { Text("Renommer") },
            text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(tv.id, name); renaming = null }) { Text("Enregistrer") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Annuler") } },
        )
    }
    deleting?.let { tv ->
        AlertDialog(
            onDismissRequest = { deleting = null }, containerColor = Palette.SurfaceHigh,
            title = { Text("Supprimer « ${tv.name} » ?") },
            text = { Text("Il faudra refaire l'appairage avec un code pour l'utiliser à nouveau.") },
            confirmButton = { TextButton(onClick = { vm.delete(tv.id); deleting = null }) { Text("Supprimer", color = Palette.Danger) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onDiagnostics: () -> Unit, onCompatibility: () -> Unit) {
    val vm: SettingsViewModel = viewModel()
    val s by vm.settings.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            ScreenHeader("Paramètres", onBack)
            SectionTitle("Retour")
            ToggleRow("Vibrations", "Retour haptique à chaque touche", s.haptics) { v -> vm.update { it.copy(haptics = v) } }
            ToggleRow("Reconnexion automatique", "Se reconnecte à la dernière TV et après une coupure", s.autoReconnect) { v -> vm.update { it.copy(autoReconnect = v) } }
            SectionTitle("Touchpad")
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Text("Double tap", color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                    DoubleTapAction.entries.forEach { a ->
                        Row(Modifier.fillMaxWidth().clickable { vm.update { it.copy(doubleTap = a) } }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = s.doubleTap == a, onClick = { vm.update { it.copy(doubleTap = a) } })
                            Text(a.label, color = Palette.TextHigh)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Sensibilité : ${"%.1f".format(s.touchSensitivity)}×", color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                    Slider(s.touchSensitivity, { v -> vm.update { it.copy(touchSensitivity = v) } }, valueRange = 0.5f..2f,
                        colors = SliderDefaults.colors(thumbColor = Palette.Glow, activeTrackColor = Palette.Violet))
                }
            }
            SectionTitle("Aide")
            SecondaryButton("Diagnostic réseau", Modifier.fillMaxWidth(), Icons.Rounded.NetworkCheck, onDiagnostics)
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Compatibilité des fonctions", Modifier.fillMaxWidth(), Icons.Rounded.Info, onCompatibility)
            SectionTitle("Sécurité")
            SecondaryButton("Réinitialiser l'identité du téléphone", Modifier.fillMaxWidth(), Icons.Rounded.RemoveCircleOutline) { confirmReset = true }
            Spacer(Modifier.height(20.dp))
            Text("SmartRemote AI ${BuildConfig.VERSION_NAME} · aucune donnée envoyée sur Internet", color = Palette.TextLow, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 24.dp))
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, containerColor = Palette.SurfaceHigh,
        title = { Text("Réinitialiser ?") },
        text = { Text("Supprime la clé de sécurité du téléphone et toutes les TV enregistrées. Chaque TV devra être ré-appairée.") },
        confirmButton = { TextButton(onClick = { vm.resetIdentity(); confirmReset = false }) { Text("Réinitialiser", color = Palette.Danger) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } },
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(Palette.Surface).clickable { onChange(!checked) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Violet))
    }
}

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val vm: DiagnosticsViewModel = viewModel()
    val checks by vm.checks.collectAsState()
    val running by vm.running.collectAsState()
    var host by remember { mutableStateOf(vm.defaultHost) }
    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            ScreenHeader("Diagnostic", onBack)
            Text("Teste le Wi-Fi, le réseau et le service Android TV Remote de la TV, étape par étape.", color = Palette.TextLow)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(host, { host = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.fillMaxWidth(), label = { Text("Adresse IP de la TV") }, singleLine = true)
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Lancer le diagnostic", Modifier.fillMaxWidth(), loading = running, icon = Icons.Rounded.NetworkCheck) { vm.run(host) }
            Spacer(Modifier.height(16.dp))
            checks.forEach { c ->
                val (icon, color) = when (c.status) {
                    CheckStatus.OK -> Icons.Rounded.CheckCircle to Palette.Success
                    CheckStatus.WARNING -> Icons.Rounded.Warning to Palette.Warning
                    CheckStatus.ERROR -> Icons.Rounded.ErrorOutline to Palette.Danger
                    CheckStatus.SKIPPED -> Icons.Rounded.Info to Palette.TextLow
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(Palette.Surface).padding(14.dp)) {
                    Icon(icon, null, tint = color)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(c.title, color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                        Text(c.detail, color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private val compatibilityRows = listOf(
    Triple("Navigation ↑ ↓ ← → et OK", true, "Touches D-pad standard, prises en charge par toutes les TV compatibles."),
    Triple("Retour, Accueil", true, "Universel."),
    Triple("Volume +/−, Muet", true, "Si le son passe par une barre de son HDMI-ARC, la TV relaie la commande (CEC)."),
    Triple("Lecture/Pause, avance/retour rapides", true, "Dépend de l'application à l'écran."),
    Triple("Menu", false, "Souvent ignoré par Google TV (dont TCL) : la touche est envoyée mais peut n'avoir aucun effet."),
    Triple("Power", false, "Mise en veille : oui. Allumage : uniquement si « Mise en marche via le réseau / Wi-Fi » est activée sur la TV."),
    Triple("Touchpad", true, "Les gestes sont convertis en flèches et OK : le protocole n'a pas de curseur souris."),
    Triple("Clavier", false, "Fonctionne quand un champ de recherche système a le focus. Les applis à clavier intégré (ex. Netflix) ne le reçoivent pas."),
    Triple("Raccourcis YouTube/Netflix/Prime", false, "Ouvre l'application si elle est installée et accepte les liens."),
)

@Composable
fun CompatibilityScreen(onBack: () -> Unit) {
    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            ScreenHeader("Compatibilité", onBack)
            compatibilityRows.forEach { (title, full, detail) ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(Palette.Surface).padding(14.dp)) {
                    Icon(if (full) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, null, tint = if (full) Palette.Success else Palette.Warning)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(title, color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                        Text(detail, color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

package com.lypix66.smartremoteai.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lypix66.smartremoteai.ui.BluetoothViewModel
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.PrimaryButton
import com.lypix66.smartremoteai.ui.components.SecondaryButton
import com.lypix66.smartremoteai.ui.components.SectionTitle
import com.lypix66.smartremoteai.ui.theme.Palette

@Composable
fun BluetoothScreen(onBack: () -> Unit, onConnected: () -> Unit) {
    val vm: BluetoothViewModel = viewModel()
    val message by vm.message.collectAsState()
    val bonded by vm.bonded.collectAsState()
    val registered by vm.registered.collectAsState()
    val connected by vm.connected.collectAsState()
    val busy by vm.busy.collectAsState()

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refresh(); vm.prepare() }
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refresh() }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refresh(); vm.prepare() }

    fun askPermissions() {
        if (Build.VERSION.SDK_INT >= 31) permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE))
        else vm.prepare()
    }

    LaunchedEffect(Unit) { vm.refresh(); askPermissions() }
    // The TV paired and connected to the phone by itself: save it and open the remote.
    LaunchedEffect(connected) { connected?.let { vm.save(it); onConnected() } }

    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            ScreenHeader("Mode Bluetooth", onBack)
            Text(
                "Le téléphone devient une télécommande / un clavier Bluetooth. Aucun Wi-Fi nécessaire. Fonctionne avec les TV Android TV / Google TV et les Fire TV qui acceptent les accessoires Bluetooth (pas les TV Roku).",
                color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium,
            )
            message?.let {
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text(it, color = Palette.Warning, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Autoriser", Modifier.weight(1f)) { askPermissions() }
                            SecondaryButton("Activer le Bluetooth", Modifier.weight(1f)) {
                                runCatching { enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                            }
                        }
                    }
                }
            }
            SectionTitle("1 · Première fois : appairer depuis la TV")
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Text(if (registered) "Mode télécommande Bluetooth actif ✓" else "Mode télécommande Bluetooth inactif", color = if (registered) Palette.Success else Palette.TextLow, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "1. Touche « Rendre visible » ci-dessous.\n" +
                            "2. Sur la TV : Paramètres → Télécommandes et accessoires → Ajouter un accessoire (Fire TV : Manettes et appareils Bluetooth → Autres appareils Bluetooth).\n" +
                            "3. Choisis « ${vm.phoneName} » et confirme le code sur les deux écrans.\n" +
                            "4. L'application ouvre la télécommande dès que la TV est connectée.",
                        color = Palette.TextHigh, style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Rendre visible (2 min)", Modifier.fillMaxWidth(), icon = Icons.Rounded.BluetoothSearching) {
                        vm.prepare()
                        runCatching { discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)) }
                    }
                }
            }
            SectionTitle("2 · Déjà appairée : se connecter")
            if (bonded.isEmpty()) Text("Aucun appareil Bluetooth appairé.", color = Palette.TextLow)
            bonded.forEach { d ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(Palette.Surface).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (d.name.contains("tv", true)) Icons.Rounded.Tv else Icons.Rounded.Bluetooth, null, tint = Palette.Glow)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                        Text(d.address, color = Palette.TextLow, style = MaterialTheme.typography.labelSmall)
                    }
                    SecondaryButton(if (busy) "…" else "Connecter", Modifier.width(130.dp)) { if (!busy) vm.connect(d) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

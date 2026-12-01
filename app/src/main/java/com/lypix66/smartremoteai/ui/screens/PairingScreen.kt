package com.lypix66.smartremoteai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lypix66.smartremoteai.ui.PairingUiState
import com.lypix66.smartremoteai.ui.PairingViewModel
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.PrimaryButton
import com.lypix66.smartremoteai.ui.components.SecondaryButton
import com.lypix66.smartremoteai.ui.theme.Palette
import kotlinx.coroutines.delay

@Composable
fun PairingScreen(onBack: () -> Unit, onPaired: () -> Unit, onDiagnostics: () -> Unit) {
    val vm: PairingViewModel = viewModel()
    val state by vm.state.collectAsState()
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(state) {
        when (state) {
            is PairingUiState.WaitingCode -> { delay(150); runCatching { focus.requestFocus() } }
            PairingUiState.Success -> { delay(900); onPaired() }
            else -> Unit
        }
    }

    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 20.dp)) {
            ScreenHeader("Appairage", onBack)
            Text(vm.name, style = MaterialTheme.typography.titleLarge, color = Palette.TextHigh)
            Text(vm.host, style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow)
            Spacer(Modifier.height(28.dp))
            when (val s = state) {
                PairingUiState.Starting -> Busy(if (vm.isFireTv) "Réveil de la Fire TV et demande d'un code…" else "Demande d'un code à la TV…")
                PairingUiState.Submitting -> Busy("Vérification du code…")
                PairingUiState.Success -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Success, modifier = Modifier.size(72.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("TV appairée. Connexion en cours…", color = Palette.TextHigh, style = MaterialTheme.typography.titleMedium)
                }
                is PairingUiState.WaitingCode -> {
                    Text("Saisis le code affiché sur la TV", style = MaterialTheme.typography.titleMedium, color = Palette.TextHigh)
                    Spacer(Modifier.height(16.dp))
                    BasicTextField(
                        value = code,
                        onValueChange = { v -> code = v.uppercase().filter { it in vm.codeAlphabet }.take(vm.codeLength) },
                        modifier = Modifier.focusRequester(focus),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = if (vm.isFireTv) KeyboardType.NumberPassword else KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (code.length == vm.codeLength) vm.submit(code) }),
                        decorationBox = {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(vm.codeLength) { i ->
                                    val ch = code.getOrNull(i)?.toString().orEmpty()
                                    val active = i == code.length
                                    Box(
                                        Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface)
                                            .border(if (active) 2.dp else 1.dp, if (active) Palette.Glow else Palette.Stroke, RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text(ch, fontSize = 28.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Palette.TextHigh) }
                                }
                            }
                        },
                    )
                    s.error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = Palette.Danger, style = MaterialTheme.typography.bodyMedium) }
                    Spacer(Modifier.height(12.dp))
                    Text(if (vm.isFireTv) "Code à 4 chiffres affiché sur la Fire TV (valable 5 minutes)." else "Le code contient des chiffres et les lettres A à F.", color = Palette.TextLow, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    PrimaryButton("Valider", Modifier.fillMaxWidth(), enabled = code.length == vm.codeLength) { vm.submit(code) }
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Nouveau code", Modifier.fillMaxWidth(), Icons.Rounded.Refresh) { code = ""; vm.start() }
                    Spacer(Modifier.height(14.dp))
                }
                is PairingUiState.Failed -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text("Appairage impossible", color = Palette.Danger, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(s.error, color = Palette.TextHigh, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    PrimaryButton("Réessayer", Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh) { code = ""; vm.start() }
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Diagnostic réseau", Modifier.fillMaxWidth(), onClick = onDiagnostics)
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun Busy(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Palette.Glow)
        Spacer(Modifier.height(16.dp))
        Text(text, color = Palette.TextLow, textAlign = TextAlign.Center)
    }
}

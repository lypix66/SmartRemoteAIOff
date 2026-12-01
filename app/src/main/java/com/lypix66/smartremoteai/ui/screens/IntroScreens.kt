package com.lypix66.smartremoteai.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lypix66.smartremoteai.ui.components.AppLogo
import com.lypix66.smartremoteai.ui.components.GlassCard
import com.lypix66.smartremoteai.ui.components.GlowBackground
import com.lypix66.smartremoteai.ui.components.PrimaryButton
import com.lypix66.smartremoteai.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(onDone: () -> Unit) {
    val scale = remember { Animatable(0.6f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
        alpha.animateTo(1f, tween(600))
        delay(700)
        onDone()
    }
    GlowBackground {
        Column(Modifier.align(Alignment.Center).scale(scale.value).alpha(alpha.value), horizontalAlignment = Alignment.CenterHorizontally) {
            AppLogo(140.dp)
            Spacer(Modifier.height(20.dp))
            Text("SmartRemote", style = MaterialTheme.typography.displaySmall, color = Palette.TextHigh)
            Text("A I", style = MaterialTheme.typography.titleLarge, color = Palette.Glow)
        }
    }
}

private data class OnboardingPage(val icon: ImageVector, val title: String, val body: String)

private val pages = listOf(
    OnboardingPage(Icons.Rounded.Wifi, "Même réseau Wi-Fi", "Ton téléphone et ta TV Android TV / Google TV doivent être connectés au même réseau Wi-Fi (pas de réseau invité)."),
    OnboardingPage(Icons.Rounded.Lock, "Appairage sécurisé", "La première fois, la TV affiche un code à 6 caractères. Saisis-le dans l'application : c'est le système officiel de Google, aucune connexion n'est possible sans lui."),
    OnboardingPage(Icons.Rounded.Link, "Reconnexion automatique", "Ensuite, l'application se reconnecte toute seule. Si quelque chose bloque, l'écran Diagnostic t'explique pourquoi."),
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    GlowBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onFinish) { Text("Passer", color = Palette.TextLow) }
            }
            Spacer(Modifier.weight(1f))
            AnimatedContent(
                targetState = index,
                transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut()) },
                label = "onboarding",
            ) { i ->
                val page = pages[i]
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.size(120.dp).clip(CircleShape).background(Palette.violetGradient), contentAlignment = Alignment.Center) {
                        Icon(page.icon, null, tint = Palette.TextHigh, modifier = Modifier.size(52.dp))
                    }
                    Spacer(Modifier.height(36.dp))
                    Text(page.title, style = MaterialTheme.typography.headlineMedium, color = Palette.TextHigh, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Text(page.body, style = MaterialTheme.typography.bodyLarge, color = Palette.TextLow, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.weight(1f))
            if (index == pages.lastIndex) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Sur une TV TCL : vérifie que l'application « Android TV Remote Service » est à jour (Play Store de la TV) et active « Mise en marche via le réseau » dans Paramètres → Système → Alimentation.", style = MaterialTheme.typography.bodyMedium, color = Palette.TextLow)
                }
                Spacer(Modifier.height(16.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                pages.indices.forEach { i ->
                    Box(Modifier.padding(4.dp).width(if (i == index) 22.dp else 8.dp).height(8.dp).clip(CircleShape).background(if (i == index) Palette.Glow else Palette.Stroke))
                }
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton(if (index == pages.lastIndex) "Rechercher ma TV" else "Suivant", Modifier.fillMaxWidth()) {
                if (index < pages.lastIndex) index++ else onFinish()
            }
        }
    }
}

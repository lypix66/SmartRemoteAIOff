package com.lypix66.smartremoteai.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lypix66.smartremoteai.ui.theme.LocalHaptics
import com.lypix66.smartremoteai.ui.theme.Palette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Deep black background with two soft violet light sources. */
@Composable
fun GlowBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(Palette.Void)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(Palette.Violet.copy(alpha = 0.28f), Color.Transparent), center = Offset(size.width * 0.15f, size.height * 0.05f), radius = size.width * 0.9f),
                radius = size.width * 0.9f, center = Offset(size.width * 0.15f, size.height * 0.05f),
            )
            drawCircle(
                Brush.radialGradient(listOf(Palette.Electric.copy(alpha = 0.14f), Color.Transparent), center = Offset(size.width * 0.95f, size.height * 0.85f), radius = size.width * 0.8f),
                radius = size.width * 0.8f, center = Offset(size.width * 0.95f, size.height * 0.85f),
            )
        }
        content()
    }
}

@Composable
fun rememberHaptic(): () -> Unit {
    val view = LocalView.current
    val enabled = LocalHaptics.current
    return remember(view, enabled) { { if (enabled) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) } }
}

/**
 * Rounded remote key with press animation and haptics.
 * [repeat] = keeps firing while held (navigation, volume).
 */
@Composable
fun RemoteKey(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    repeat: Boolean = false,
    shape: Shape = RoundedCornerShape(22.dp),
    background: Brush = Palette.buttonGradient,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.55f, stiffness = 900f), label = "keyScale")
    val haptic = rememberHaptic()
    val click by rememberUpdatedState(onClick)
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(shape)
            .background(background)
            .border(1.dp, if (pressed) Palette.Glow.copy(alpha = 0.8f) else Palette.Stroke, shape)
            .pointerInput(enabled, repeat) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    pressed = true
                    haptic(); click()
                    var job: Job? = null
                    if (repeat) job = scope.launch { delay(420); while (true) { click(); delay(110) } }
                    tryAwaitRelease()
                    job?.cancel()
                    pressed = false
                })
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun IconKey(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, repeat: Boolean = false, tint: Color = Palette.TextHigh, onClick: () -> Unit) {
    RemoteKey(modifier, enabled, repeat, onClick = onClick) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
fun StatusDot(color: Color, pulsing: Boolean = false) {
    val alpha by animateFloatAsState(if (pulsing) 0.5f else 1f, label = "dot")
    Box(Modifier.size(9.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Palette.Surface.copy(alpha = 0.85f))
            .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
            .padding(18.dp),
    ) { content() }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    RemoteKey(
        modifier = modifier.height(56.dp),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(18.dp),
        background = Palette.violetGradient,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            else if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            if (loading || icon != null) Spacer(Modifier.width(10.dp))
            Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    RemoteKey(modifier = modifier.height(52.dp), shape = RoundedCornerShape(16.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, tint = Palette.Glow, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, color = Palette.TextHigh, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun AppLogo(size: Dp = 96.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(Palette.Electric.copy(alpha = 0.55f), Color.Transparent)), radius = this.size.minDimension / 2f)
        }
        Box(
            Modifier.size(size * 0.62f).clip(RoundedCornerShape(size * 0.2f)).background(Palette.violetGradient),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(size * 0.12f).clip(CircleShape).background(Color.White))
                Spacer(Modifier.height(size * 0.05f))
                Box(Modifier.width(size * 0.26f).height(size * 0.05f).clip(CircleShape).background(Color.White.copy(alpha = 0.8f)))
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelSmall, color = Palette.TextLow, fontWeight = FontWeight.SemiBold)
}

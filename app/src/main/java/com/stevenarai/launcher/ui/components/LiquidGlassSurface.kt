package com.stevenarai.launcher.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import com.stevenarai.launcher.audio.LocalSoundEffectPlayer
import com.stevenarai.launcher.ui.glass.GlassRegion
import com.stevenarai.launcher.ui.glass.GlassRegionRegistry
import com.stevenarai.launcher.ui.theme.PureWhite
import java.util.UUID

val LocalGlassRegionRegistry = compositionLocalOf<GlassRegionRegistry?> { null }

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    isFocusedOverride: Boolean? = null,
    focusScale: Float = 1.0f,
    tintColor: Color = Color(0xFF0E162B),
    opacityOverride: Float? = null,
    glassLayer: Int = 0,
    orderIndex: Int = 0,
    regionKey: String? = null,
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val registry = LocalGlassRegionRegistry.current
    val soundEffects = LocalSoundEffectPlayer.current
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { cornerRadius.toPx() }
    val resolvedId = remember(regionKey) { regionKey ?: UUID.randomUUID().toString() }
    val mountUptimeMs = remember { SystemClock.uptimeMillis() }

    val interactionSource = remember { MutableInteractionSource() }
    val interactionFocused by interactionSource.collectIsFocusedAsState()
    var internalFocused by remember { mutableStateOf(false) }
    val isFocused = isFocusedOverride ?: (interactionFocused || internalFocused)
    var prevFocusState by remember { mutableStateOf(false) }

    LaunchedEffect(isFocused) {
        if (onClick != null && isFocused && !prevFocusState &&
            (SystemClock.uptimeMillis() - mountUptimeMs) > 120L
        ) {
            soundEffects?.playMove()
        }
        prevFocusState = isFocused
    }

    val animatedScale by animateFloatAsState(
        targetValue = if (isFocused) focusScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "glass_scale"
    )

    val focusProgress by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "glass_focus_progress"
    )

    var lastBounds by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(
        registry,
        resolvedId,
        lastBounds,
        cornerRadiusPx,
        focusProgress,
        tintColor,
        opacityOverride,
        glassLayer,
        orderIndex
    ) {
        if (registry != null && lastBounds.width > 0f && lastBounds.height > 0f) {
            registry.upsert(
                GlassRegion(
                    id = resolvedId,
                    layer = glassLayer,
                    left = lastBounds.left,
                    top = lastBounds.top,
                    right = lastBounds.right,
                    bottom = lastBounds.bottom,
                    cornerRadiusPx = cornerRadiusPx,
                    focusBoost = focusProgress,
                    tintColor = tintColor,
                    opacityOverride = opacityOverride,
                    orderIndex = orderIndex
                )
            )
        }
    }

    DisposableEffect(registry, resolvedId) {
        onDispose {
            registry?.remove(resolvedId)
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    val clickableModifier = if (onClick != null) {
        Modifier
            .onFocusChanged { internalFocused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = PureWhite.copy(alpha = 0.35f)),
                role = Role.Button,
                onClick = {
                    soundEffects?.playEnter()
                    onClick()
                }
            )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
            }
            .onGloballyPositioned { coords ->
                lastBounds = coords.boundsInRoot()
            }
            .clip(shape)
            .then(clickableModifier)
            .padding(contentPadding),
        contentAlignment = contentAlignment
    ) {
        CompositionLocalProvider(LocalContentColor provides PureWhite) {
            content()
        }
    }
}

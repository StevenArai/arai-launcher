package com.stevenarai.launcher.ui.intro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieFeatureFlag
import com.stevenarai.launcher.R
import com.stevenarai.launcher.audio.IntroAudioSyncPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlin.math.min

private data class PreparedIntroAssets(
    val composition: LottieComposition?,
    val audioReady: Boolean
)

/**
 * Full-screen synchronized startup intro overlay:
 * 1. Highest-priority preload & audio-clock-locked playback of `intro_lottie.json` + `sfx_system_ready.wav`.
 * 2. Waits until intro playback finishes AND all background desktop content is ready.
 * 3. Accelerates `z` logarithmically, scaling via `size = d / (d - z)` toward infinity while
 *    morphing the Lottie from normal overlay into a live desktop cutout mask, then destroys itself.
 */
@Composable
fun StartupIntroOverlay(
    isDesktopContentReady: Boolean,
    onIntroDestroyed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestDesktopReady by rememberUpdatedState(isDesktopContentReady)
    val latestOnDestroyed by rememberUpdatedState(onIntroDestroyed)

    val audioPlayer = remember(context) { IntroAudioSyncPlayer(context) }
    var preparedAssets by remember { mutableStateOf<PreparedIntroAssets?>(null) }

    var phase by remember { mutableStateOf(IntroPhase.PREPARING) }
    var lottieProgress by remember { mutableFloatStateOf(0f) }
    var zoomState by remember { mutableStateOf(IntroZoomState()) }

    val lottieDrawable = remember {
        LottieDrawable().apply {
            enableFeatureFlag(LottieFeatureFlag.MergePathsApi19, true)
            repeatCount = 0
        }
    }

    val dstOutPaint = remember {
        Paint().apply {
            blendMode = BlendMode.DstOut
            isAntiAlias = true
        }
    }
    val overlayAlphaPaint = remember {
        Paint().apply {
            isAntiAlias = true
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioPlayer.release()
            runCatching { lottieDrawable.clearComposition() }
        }
    }

    // Highest-priority concurrent preload of Lottie composition + system-ready PCM buffer
    LaunchedEffect(Unit) {
        val compDeferred = async(Dispatchers.IO) {
            withContext(Dispatchers.IO) {
                LottieCompositionFactory.fromRawResSync(context, R.raw.intro_lottie).value
            }
        }
        val audioDeferred = async(Dispatchers.IO) {
            audioPlayer.prepare(R.raw.sfx_system_ready)
        }
        preparedAssets = PreparedIntroAssets(
            composition = compDeferred.await(),
            audioReady = audioDeferred.await()
        )
    }

    // Frame-locked sync loop + logarithmic z zoom-to-mask state machine
    LaunchedEffect(preparedAssets) {
        val assets = preparedAssets ?: return@LaunchedEffect
        val comp = assets.composition
        if (comp == null) {
            phase = IntroPhase.DESTROYED
            audioPlayer.release()
            latestOnDestroyed()
            return@LaunchedEffect
        }

        lottieDrawable.composition = comp
        lottieDrawable.setBounds(0, 0, comp.bounds.width(), comp.bounds.height())

        val durationSec = (comp.duration / 1000f).coerceAtLeast(0.1f)
        phase = IntroPhase.PLAYING_INTRO
        audioPlayer.startSynced()

        var maxObservedSyncSec = 0f
        var prevFrameNanos = 0L

        while (phase != IntroPhase.DESTROYED) {
            withFrameNanos { frameNanos ->
                val dt = if (prevFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNanos = frameNanos

                when (phase) {
                    IntroPhase.PLAYING_INTRO -> {
                        val audioSec = audioPlayer.getPlaybackSeconds()
                        maxObservedSyncSec = maxOf(maxObservedSyncSec, audioSec)
                        val prog = (maxObservedSyncSec / durationSec).coerceIn(0f, 1f)
                        lottieProgress = prog

                        if (prog >= 1f && latestDesktopReady) {
                            phase = IntroPhase.ZOOMING_TO_MASK
                            zoomState = IntroZoomState()
                        }
                    }

                    IntroPhase.ZOOMING_TO_MASK -> {
                        lottieProgress = 1f
                        val nextZoom = IntroZoomMath.stepZoomState(zoomState, dt)
                        zoomState = nextZoom
                        if (nextZoom.reachedInf) {
                            phase = IntroPhase.DESTROYED
                        }
                    }

                    IntroPhase.PREPARING, IntroPhase.DESTROYED -> Unit
                }
            }
        }

        audioPlayer.release()
        runCatching { lottieDrawable.clearComposition() }
        latestOnDestroyed()
    }

    if (phase == IntroPhase.DESTROYED) return

    val comp = preparedAssets?.composition
    Box(
        modifier = modifier
            .fillMaxSize()
            .focusable()
            .onPreviewKeyEvent { true }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            }
    ) {
        if (phase == IntroPhase.PREPARING || comp == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        } else {
            val maskBlend = zoomState.maskBlend.coerceIn(0f, 1f)
            val overlayAlpha = (1f - maskBlend).coerceIn(0f, 1f)
            val useOffscreenMask = maskBlend > 0.001f

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        compositingStrategy = if (useOffscreenMask) {
                            CompositingStrategy.Offscreen
                        } else {
                            CompositingStrategy.Auto
                        }
                    }
            ) {
                val compW = comp.bounds.width().toFloat().coerceAtLeast(1f)
                val compH = comp.bounds.height().toFloat().coerceAtLeast(1f)
                val baseFitScale = min(size.width / compW, size.height / compH)
                val totalScale = baseFitScale * zoomState.scale
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val compCx = compW * 0.5f
                val compCy = compH * 0.5f
                val fullBounds = Rect(0f, 0f, size.width, size.height)

                lottieDrawable.progress = lottieProgress

                // Full-bleed black base: non-16:9 screens must never leak the desktop
                // through the letterboxed sides while the intro is playing.
                drawRect(color = Color.Black, alpha = 1f)

                // Step 1: Dark mask veil around the mascot cutout as Lottie becomes a desktop mask
                if (useOffscreenMask) {
                    drawRect(
                        color = Color.Black,
                        alpha = maskBlend
                    )
                }

                drawIntoCanvas { canvas ->
                    val nativeCanvas = canvas.nativeCanvas

                    // Step 2: Punch crisp vector cutout through the mask veil via DstOut
                    if (useOffscreenMask) {
                        canvas.saveLayer(fullBounds, dstOutPaint)
                        nativeCanvas.translate(cx, cy)
                        nativeCanvas.scale(totalScale, totalScale)
                        nativeCanvas.translate(-compCx, -compCy)
                        lottieDrawable.draw(nativeCanvas)
                        canvas.restore()
                    }

                    // Step 3: Draw normal Lottie overlay fading out (1 -> 0) into the mask reveal
                    if (overlayAlpha > 0.001f) {
                        if (overlayAlpha < 0.999f) {
                            overlayAlphaPaint.alpha = overlayAlpha
                            canvas.saveLayer(fullBounds, overlayAlphaPaint)
                            nativeCanvas.translate(cx, cy)
                            nativeCanvas.scale(totalScale, totalScale)
                            nativeCanvas.translate(-compCx, -compCy)
                            lottieDrawable.draw(nativeCanvas)
                            canvas.restore()
                        } else {
                            nativeCanvas.save()
                            nativeCanvas.translate(cx, cy)
                            nativeCanvas.scale(totalScale, totalScale)
                            nativeCanvas.translate(-compCx, -compCy)
                            lottieDrawable.draw(nativeCanvas)
                            canvas.restore()
                        }
                    }
                }
            }
        }
    }
}

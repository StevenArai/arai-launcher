package com.stevenarai.launcher.ui.intro

import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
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
import kotlin.math.roundToInt
import kotlin.random.Random

private data class PreparedIntroAssets(
    val composition: LottieComposition?,
    val audioReady: Boolean
)

/**
 * Full-screen synchronized startup intro overlay:
 * 1. Highest-priority preload & audio-clock-locked playback of `intro_lottie.json` + `sfx_system_ready.wav`.
 * 2. Waits until intro playback finishes AND all background desktop content is ready.
 * 3. One randomized ghost draw approximates motion blur: each moving shape is scattered along
 *    its own path (progress rewind while playing, scale rewind while the logarithmic `z` zoom
 *    accelerates); the GL renderer takes over the black veil and punches the refracted
 *    silhouette hole once [IntroRevealController.pendingMask] is uploaded.
 */
@Composable
fun StartupIntroOverlay(
    isDesktopContentReady: Boolean,
    revealController: IntroRevealController,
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
    var frameDtSec by remember { mutableFloatStateOf(1f / 60f) }
    var ghostEnabled by remember { mutableStateOf(true) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val lottieDrawable = remember {
        LottieDrawable().apply {
            enableFeatureFlag(LottieFeatureFlag.MergePathsApi19, true)
            repeatCount = 0
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioPlayer.release()
            revealController.reset()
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

        val compW = comp.bounds.width().toFloat().coerceAtLeast(1f)
        val compH = comp.bounds.height().toFloat().coerceAtLeast(1f)
        val durationSec = (comp.duration / 1000f).coerceAtLeast(0.1f)

        fun publishReveal() {
            val width = canvasSize.width
            val height = canvasSize.height
            if (width <= 0 || height <= 0) return
            val state = zoomState
            val baseFit = min(width / compW, height / compH)
            revealController.request = RevealFrame(
                compWidth = compW,
                compHeight = compH,
                canvasWidth = width,
                canvasHeight = height,
                viewCenterX = width * 0.5f,
                viewCenterY = height * 0.5f,
                compScale = baseFit * state.scale,
                zoomStep = state.zoomStep,
                zoomBlurPx = IntroMotionBlur.zoomBlurPx(state.zoomStep, width, height),
                quality = if (width > 2560) 0 else 1
            )
        }

        phase = IntroPhase.PLAYING_INTRO
        audioPlayer.startSynced()

        var maxObservedSyncSec = 0f
        var prevFrameNanos = 0L
        var slowFrames = 0

        while (phase != IntroPhase.DESTROYED) {
            withFrameNanos { frameNanos ->
                val dt = if (prevFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - prevFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNanos = frameNanos
                frameDtSec = dt
                slowFrames = if (dt > 0.020f) slowFrames + 1 else 0
                ghostEnabled = slowFrames < 2

                when (phase) {
                    IntroPhase.PLAYING_INTRO -> {
                        val audioSec = audioPlayer.getPlaybackSeconds()
                        maxObservedSyncSec = maxOf(maxObservedSyncSec, audioSec)
                        val prog = (maxObservedSyncSec / durationSec).coerceIn(0f, 1f)
                        lottieProgress = prog

                        if (prog >= 1f && latestDesktopReady) {
                            phase = IntroPhase.ZOOMING_TO_MASK
                            zoomState = IntroZoomState()
                            val mask = rasterizeIntroMask(lottieDrawable, comp)
                            if (mask != null && canvasSize.width > 0 && canvasSize.height > 0) {
                                revealController.pendingMask = mask
                                revealController.veilRendered = false
                                revealController.active = true
                                publishReveal()
                            } else {
                                // No GL veil available: reveal the desktop directly instead of staying black.
                                revealController.veilRendered = true
                            }
                        }
                    }

                    IntroPhase.ZOOMING_TO_MASK -> {
                        lottieProgress = 1f
                        val nextZoom = IntroZoomMath.stepZoomState(zoomState, dt)
                        zoomState = nextZoom
                        if (nextZoom.reachedInf) {
                            phase = IntroPhase.DESTROYED
                        } else if (revealController.active) {
                            publishReveal()
                        }
                    }

                    IntroPhase.PREPARING, IntroPhase.DESTROYED -> Unit
                }
            }
        }

        revealController.reset()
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
            val compW = comp.bounds.width().toFloat().coerceAtLeast(1f)
            val compH = comp.bounds.height().toFloat().coerceAtLeast(1f)
            val durationSec = (comp.duration / 1000f).coerceAtLeast(0.1f)
            val progressPerSec = 1f / durationSec

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
            ) {
                val baseFitScale = min(size.width / compW, size.height / compH)
                val zooming = phase == IntroPhase.ZOOMING_TO_MASK
                val totalScale = baseFitScale * zoomState.scale
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val compCx = compW * 0.5f
                val compCy = compH * 0.5f
                val maskBlend = zoomState.maskBlend.coerceIn(0f, 1f)
                val overlayAlpha = (1f - maskBlend).coerceIn(0f, 1f)
                val glVeilActive = revealController.veilRendered

                // Full-bleed black base: letterbox safety and cover until the GL veil acknowledges.
                if (!glVeilActive) {
                    drawRect(color = Color.Black, alpha = 1f)
                }

                if (overlayAlpha > 0.001f) {
                    val blurAmount = if (zooming) {
                        IntroMotionBlur.amount(zoomState.zoomStep)
                    } else {
                        IntroMotionBlur.PLAYBACK_AMOUNT
                    }
                    val exposureSec = IntroMotionBlur.exposureSec(frameDtSec)
                    val nativeCanvas = drawContext.canvas.nativeCanvas

                    fun drawArtwork(scale: Float, progress: Float, alpha: Float) {
                        if (alpha <= 0.002f) return
                        lottieDrawable.progress = progress
                        lottieDrawable.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
                        nativeCanvas.save()
                        nativeCanvas.translate(cx, cy)
                        nativeCanvas.scale(scale, scale)
                        nativeCanvas.translate(-compCx, -compCy)
                        lottieDrawable.draw(nativeCanvas)
                        nativeCanvas.restore()
                    }

                    // Single randomized ghost under the opaque current frame: each moving shape
                    // lands on a random point of its own path, so trails scatter instead of
                    // stacking discrete copies. Dropped on slow frames.
                    val ghostAlpha = blurAmount * overlayAlpha
                    if (ghostEnabled && ghostAlpha > 0.01f) {
                        val fraction = IntroMotionBlur.ghostFraction(Random.nextFloat())
                        drawArtwork(
                            scale = if (zooming) {
                                IntroMotionBlur.ghostScale(totalScale, zoomState.zoomStep, fraction)
                            } else {
                                totalScale
                            },
                            progress = if (zooming) {
                                1f
                            } else {
                                IntroMotionBlur.ghostProgress(
                                    lottieProgress,
                                    progressPerSec,
                                    exposureSec,
                                    fraction
                                )
                            },
                            alpha = ghostAlpha
                        )
                    }
                    drawArtwork(
                        scale = totalScale,
                        progress = if (zooming) 1f else lottieProgress,
                        alpha = overlayAlpha
                    )
                    lottieDrawable.alpha = 255
                }
            }
        }
    }
}

private fun rasterizeIntroMask(drawable: LottieDrawable, comp: LottieComposition): Bitmap? {
    return runCatching {
        val width = comp.bounds.width().coerceAtLeast(1)
        val height = comp.bounds.height().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable.progress = 1f
        drawable.alpha = 255
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        bitmap
    }.getOrNull()
}

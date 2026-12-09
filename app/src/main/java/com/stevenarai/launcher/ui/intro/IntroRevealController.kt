package com.stevenarai.launcher.ui.intro

import android.graphics.Bitmap
import kotlin.math.min

/**
 * One published frame of the intro reveal, consumed by the GL renderer.
 * [mask] is intentionally absent: the static silhouette lives in [IntroRevealController.pendingMask]
 * so a single missed frame can never lose the mask upload.
 */
data class RevealFrame(
    val compWidth: Float,
    val compHeight: Float,
    val canvasWidth: Int,
    val canvasHeight: Int,
    val viewCenterX: Float,
    val viewCenterY: Float,
    val compScale: Float,
    val zoomStep: Float,
    val zoomBlurPx: Float,
    val quality: Int
)

/**
 * Single-writer (Compose frame loop) / single-reader (GL thread) bridge for the intro reveal.
 * Plain volatile fields are enough: the GL side only needs the latest published snapshot.
 */
class IntroRevealController {
    @Volatile
    var active: Boolean = false

    @Volatile
    var veilRendered: Boolean = false

    @Volatile
    var pendingMask: Bitmap? = null

    @Volatile
    var request: RevealFrame? = null

    fun reset() {
        active = false
        veilRendered = false
        pendingMask = null
        request = null
    }
}

/**
 * Motion-blur math for the intro. Instead of temporal accumulation (multiple taps), one extra
 * ghost of the Lottie frame is drawn at a randomized point inside the exposure interval: every
 * moving shape is therefore displaced along its own motion path by a random amount, and the
 * random value changes every frame so the ghost scatters into a directional smear. Two draws
 * per frame total; the ghost is dropped entirely on slow frames.
 */
object IntroMotionBlur {
    const val PLAYBACK_AMOUNT = 0.45f
    const val MAX_AMOUNT = 0.85f
    const val SHUTTER_FRAMES = 1.25f
    const val MAX_EXPOSURE_SEC = 0.05f
    const val MIN_GHOST_FRACTION = 0.3f

    fun amount(zoomStep: Float, playbackBase: Float = PLAYBACK_AMOUNT): Float {
        val zoomAmount = ((zoomStep - 1f) * 2.2f).coerceIn(0f, MAX_AMOUNT)
        return maxOf(playbackBase, zoomAmount)
    }

    /** Shutter interval the ghost may sample: a little over one display frame, clamped. */
    fun exposureSec(frameDtSec: Float): Float =
        (frameDtSec * SHUTTER_FRAMES).coerceIn(0f, MAX_EXPOSURE_SEC)

    /**
     * Random position inside the exposure window, 0 = current frame. Never returns 0 so the
     * ghost always separates from the current frame; callers pass `Random.nextFloat()`.
     */
    fun ghostFraction(random: Float): Float =
        (MIN_GHOST_FRACTION + (1f - MIN_GHOST_FRACTION) * random.coerceIn(0f, 1f)).coerceIn(0f, 1f)

    fun ghostProgress(
        progress: Float,
        progressPerSec: Float,
        exposureSec: Float,
        fraction: Float
    ): Float =
        (progress - progressPerSec * exposureSec * fraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)

    fun ghostScale(scale: Float, zoomStep: Float, fraction: Float): Float {
        val k = zoomStep.coerceAtLeast(1f)
        return (scale / Math.pow(k.toDouble(), fraction.coerceIn(0f, 1f).toDouble())).toFloat()
    }

    fun zoomBlurPx(zoomStep: Float, canvasWidth: Int, canvasHeight: Int): Float {
        val growth = (zoomStep - 1f).coerceAtLeast(0f)
        return (growth * 0.22f * min(canvasWidth, canvasHeight).toFloat()).coerceIn(0f, 96f)
    }
}

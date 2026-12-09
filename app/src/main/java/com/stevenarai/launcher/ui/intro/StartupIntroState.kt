package com.stevenarai.launcher.ui.intro

import kotlin.math.ln

enum class IntroPhase {
    PREPARING,
    PLAYING_INTRO,
    ZOOMING_TO_MASK,
    DESTROYED
}

data class IntroZoomState(
    val elapsedSec: Float = 0f,
    val z: Float = 0f,
    val velocityZ: Float = 0f,
    val scale: Float = 1f,
    val maskBlend: Float = 0f,
    val reachedInf: Boolean = false,
    /** Per-frame scale growth, used as the motion-blur streak driver. */
    val zoomStep: Float = 1f
)

/**
 * Computes the perspective depth zoom (`size = d / (d - z)`) driven by a logarithmically
 * rising acceleration on `z`, alongside the blend from normal Lottie overlay (`0f`) to
 * desktop cutout mask (`1f`) until `size` approaches infinity.
 */
object IntroZoomMath {
    const val FOCAL_DISTANCE_D = 1.0f
    const val INF_SCALE_THRESHOLD = 180.0f
    private const val MASK_BLEND_DURATION_SEC = 0.28f

    fun logarithmicAcceleration(elapsedZoomSec: Float): Float {
        return 0.45f + 2.6f * ln(1f + 4.5f * elapsedZoomSec.coerceAtLeast(0f))
    }

    fun stepZoomState(current: IntroZoomState, dtSeconds: Float): IntroZoomState {
        if (current.reachedInf) return current
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        val nextElapsed = current.elapsedSec + dt
        val accelZ = logarithmicAcceleration(current.elapsedSec)
        val nextVelZ = current.velocityZ + accelZ * dt
        val nextZ = (current.z + nextVelZ * dt).coerceAtMost(FOCAL_DISTANCE_D)
        val remaining = FOCAL_DISTANCE_D - nextZ
        val rawScale = if (remaining <= 1e-4f) {
            Float.POSITIVE_INFINITY
        } else {
            FOCAL_DISTANCE_D / remaining
        }
        val reachedInf = !rawScale.isFinite() || rawScale >= INF_SCALE_THRESHOLD
        val clampedScale = if (reachedInf) INF_SCALE_THRESHOLD else rawScale
        val maskBlend = (nextElapsed / MASK_BLEND_DURATION_SEC).coerceIn(0f, 1f)
        val prevScale = current.scale.coerceAtLeast(1e-4f)
        val zoomStep = if (reachedInf) 1f else (clampedScale / prevScale).coerceIn(1f, 1.6f)
        return IntroZoomState(
            elapsedSec = nextElapsed,
            z = nextZ,
            velocityZ = nextVelZ,
            scale = clampedScale,
            maskBlend = maskBlend,
            reachedInf = reachedInf,
            zoomStep = zoomStep
        )
    }
}

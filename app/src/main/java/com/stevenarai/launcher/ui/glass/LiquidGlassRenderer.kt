package com.stevenarai.launcher.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.Color
import com.stevenarai.launcher.ui.intro.IntroRevealController
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class GlassRenderParams(
    val blurRadiusPx: Float = 4.0f,
    val sphericalStrength: Float = 0.13f,
    val refractiveIndex: Float = 2.00f,
    val dispersionStrength: Float = 0.50f,
    val brightnessBias: Float = 0.32f,
    val noiseStrength: Float = 0.82f,
    val edgeRadialBlur: Float = 0.30f,
    val bottomScrimAlpha: Float = 0.25f,
    val isSettingsOpen: Boolean = false
)

class LiquidGlassRenderer(
    context: Context,
    private val regionRegistry: GlassRegionRegistry,
    private val scene: DesktopGlScene,
    private val density: Float,
    private val revealController: IntroRevealController? = null
) : GLSurfaceView.Renderer {

    @Volatile
    var renderParams: GlassRenderParams = GlassRenderParams()

    @Volatile
    var onFirstDesktopFrameRendered: (() -> Unit)? = null

    private var notifiedDesktopReady = false

    @Volatile
    private var pendingWallpaperId: String? = null

    @Volatile
    private var pendingBitmap: Bitmap? = null

    private val textureAtlas = DesktopTextureAtlas(context)

    private var currentWallpaperId: String? = null
    private var prevTexId = 0
    private var currTexId = 0
    private var hasPrevTex = false
    private var hasCurrTex = false
    private var prevImgW = 1280f
    private var prevImgH = 720f
    private var currImgW = 1280f
    private var currImgH = 720f

    private var crossfadeStartMs = 0L
    private val crossfadeDurationMs = 800L
    private val startTimeMs = SystemClock.uptimeMillis()
    private var lastFrameTimeMs = SystemClock.uptimeMillis()

    private var viewportWidth = 1
    private var viewportHeight = 1
    private var blurWidth = 1
    private var blurHeight = 1

    private var sharpFbo = 0
    private var sharpTex = 0
    private var blurHFbo = 0
    private var blurHTex = 0
    private var blurVFbo = 0
    private var blurVTex = 0

    private var crossfadeProgram: GlShaderProgram? = null
    private var blurProgram: GlShaderProgram? = null
    private var blitProgram: GlShaderProgram? = null
    private var dimProgram: GlShaderProgram? = null
    private var glassProgram: GlShaderProgram? = null
    private var texturedProgram: GlShaderProgram? = null
    private var introCompositeProgram: GlShaderProgram? = null
    private var scrimProgram: GlShaderProgram? = null

    private var introMaskTex = 0
    private var introMaskWidth = 0
    private var introMaskHeight = 0
    private var introSceneFbo = 0
    private var introSceneTex = 0
    private var veilAckPending = false

    private val fullscreenPosBuffer: FloatBuffer = GlShaderProgram.createFloatBuffer(
        floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    )
    private val fullscreenTexBuffer: FloatBuffer = GlShaderProgram.createFloatBuffer(
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    )
    private val quadPosArray = FloatArray(8)
    private val quadPosBuffer: FloatBuffer = GlShaderProgram.createFloatBuffer(quadPosArray)
    private val quadTexBuffer: FloatBuffer = GlShaderProgram.createFloatBuffer(
        // Top-left Bitmap UV mapping: bottom-left GL vertex -> (0,1), top-right -> (1,0)
        floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
    )

    fun submitWallpaper(wallpaperId: String, bitmap: Bitmap) {
        if (wallpaperId == currentWallpaperId || wallpaperId == pendingWallpaperId) return
        pendingBitmap = bitmap
        pendingWallpaperId = wallpaperId
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.028f, 0.043f, 0.078f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        textureAtlas.releaseAll()
        runCatching {
            crossfadeProgram = GlShaderProgram(
                LiquidGlassShaders.FULLSCREEN_QUAD_VERT,
                LiquidGlassShaders.WALLPAPER_CROSSFADE_FRAG
            )
            blurProgram = GlShaderProgram(
                LiquidGlassShaders.FULLSCREEN_QUAD_VERT,
                LiquidGlassShaders.BOX_BLUR_FRAG
            )
            blitProgram = GlShaderProgram(
                LiquidGlassShaders.FULLSCREEN_QUAD_VERT,
                LiquidGlassShaders.BLIT_FRAG
            )
            dimProgram = GlShaderProgram(
                LiquidGlassShaders.REGION_QUAD_VERT,
                LiquidGlassShaders.DIM_OVERLAY_FRAG
            )
            glassProgram = GlShaderProgram(
                LiquidGlassShaders.REGION_QUAD_VERT,
                LiquidGlassShaders.LIQUID_GLASS_FRAG
            )
            texturedProgram = GlShaderProgram(
                LiquidGlassShaders.TEXTURED_QUAD_VERT,
                LiquidGlassShaders.TEXTURED_ROUNDED_FRAG
            )
            introCompositeProgram = GlShaderProgram(
                LiquidGlassShaders.FULLSCREEN_QUAD_VERT,
                LiquidGlassShaders.INTRO_MASK_COMPOSITE_FRAG
            )
            scrimProgram = GlShaderProgram(
                LiquidGlassShaders.FULLSCREEN_QUAD_VERT,
                LiquidGlassShaders.WALLPAPER_BOTTOM_SCRIM_FRAG
            )
        }.onFailure {
            Log.e(TAG, "Failed to initialize GLES2 programs", it)
        }

        // Sampler units are program state: bind them once instead of every draw call.
        crossfadeProgram?.apply {
            use()
            bindSampler("uPrevTex", 0)
            bindSampler("uCurrTex", 1)
        }
        blurProgram?.apply {
            use()
            bindSampler("uTexture", 0)
        }
        blitProgram?.apply {
            use()
            bindSampler("uTexture", 0)
            bindSampler("uBlurredTex", 1)
        }
        glassProgram?.apply {
            use()
            bindSampler("uSharpTex", 0)
            bindSampler("uBlurredTex", 1)
        }
        texturedProgram?.apply {
            use()
            bindSampler("uTexture", 0)
            bindSampler("uBlurredTex", 1)
        }
        introCompositeProgram?.apply {
            use()
            bindSampler("uScene", 0)
            bindSampler("uMask", 1)
        }
        GLES20.glUseProgram(0)

        // Texture ids from a previous GL context are invalid here; force a mask re-upload.
        introMaskTex = 0
        introMaskWidth = 0
        introMaskHeight = 0
        veilAckPending = false

        val textures = IntArray(2)
        GLES20.glGenTextures(2, textures, 0)
        prevTexId = textures[0]
        currTexId = textures[1]
        configureLinearTexture(prevTexId)
        configureLinearTexture(currTexId)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        blurWidth = (viewportWidth / 2).coerceAtLeast(1)
        blurHeight = (viewportHeight / 2).coerceAtLeast(1)

        deleteFbos()
        val sharpPair = createFbo(viewportWidth, viewportHeight)
        sharpFbo = sharpPair.first
        sharpTex = sharpPair.second

        val blurHPair = createFbo(blurWidth, blurHeight)
        blurHFbo = blurHPair.first
        blurHTex = blurHPair.second

        val blurVPair = createFbo(blurWidth, blurHeight)
        blurVFbo = blurVPair.first
        blurVTex = blurVPair.second
    }

    fun onSurfaceDestroyed() {
        textureAtlas.releaseAll()
        deleteFbos()
        val texIds = intArrayOf(prevTexId, currTexId, introMaskTex).filter { it != 0 }.toIntArray()
        if (texIds.isNotEmpty()) {
            GLES20.glDeleteTextures(texIds.size, texIds, 0)
        }
        prevTexId = 0
        currTexId = 0
        introMaskTex = 0
        introMaskWidth = 0
        introMaskHeight = 0
        veilAckPending = false
        hasPrevTex = false
        hasCurrTex = false
        currentWallpaperId = null
        crossfadeProgram = null
        blurProgram = null
        blitProgram = null
        dimProgram = null
        glassProgram = null
        texturedProgram = null
        introCompositeProgram = null
    }

    override fun onDrawFrame(gl: GL10?) {
        uploadPendingWallpaperIfAny()

        val cfProg = crossfadeProgram ?: return
        val bProg = blurProgram ?: return
        val blProg = blitProgram ?: return
        val dProg = dimProgram ?: return
        val gProg = glassProgram ?: return
        val tProg = texturedProgram ?: return

        // Intro reveal: promote the deferred ack first, then make sure the static silhouette
        // is uploaded before allowing the scene to be redirected into the offscreen FBO.
        val controller = revealController
        if (veilAckPending) {
            controller?.veilRendered = true
            veilAckPending = false
        }
        if (controller?.active == true && introMaskTex == 0) {
            controller.pendingMask?.let { mask ->
                if (!mask.isRecycled) uploadIntroMask(mask)
            }
        }
        val revealRequest = controller?.request
        val revealActive = controller?.active == true &&
            introCompositeProgram != null &&
            introMaskTex != 0 &&
            introMaskWidth > 0 &&
            introMaskHeight > 0 &&
            revealRequest != null
        if (revealActive && introSceneFbo == 0) {
            val pair = createFbo(viewportWidth, viewportHeight)
            introSceneFbo = pair.first
            introSceneTex = pair.second
        } else if (!revealActive && introSceneFbo != 0) {
            deleteIntroSceneFbo()
        }
        if (controller?.active == true && (introCompositeProgram == null || introMaskTex == 0)) {
            // The GL veil cannot draw: let Compose drop its black cover rather than stay black.
            controller.veilRendered = true
        }

        val params = renderParams
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameTimeMs).coerceIn(1L, 50L)) / 1000f
        lastFrameTimeMs = now

        val snap = scene.snapshot
        val layout = scene.stepAndBuildLayout(viewportWidth.toFloat(), viewportHeight.toFloat(), dt)
        val launchState = layout.launchTransition

        val mixProgress = if (!hasPrevTex) 1f else {
            ((now - crossfadeStartMs).toFloat() / crossfadeDurationMs.toFloat()).coerceIn(0f, 1f)
        }
        val elapsedSec = (now - startTimeMs) / 1000f
        val kenBurnsScale = 1.0f + 0.022f * ((sin(elapsedSec * 0.18f) + 1f) * 0.5f) + (launchState?.bgZoomExtra ?: 0f)

        // Pass 1: Sharp crossfaded wallpaper -> sharpFbo
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sharpFbo)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES20.glDisable(GLES20.GL_BLEND)

        cfProg.use()
        bindTextureUnit(0, prevTexId)
        bindTextureUnit(1, currTexId)
        GLES20.glUniform1f(cfProg.getUniformLocation("uHasPrev"), if (hasPrevTex) 1f else 0f)
        GLES20.glUniform1f(cfProg.getUniformLocation("uHasCurr"), if (hasCurrTex) 1f else 0f)
        GLES20.glUniform1f(cfProg.getUniformLocation("uMix"), mixProgress)
        GLES20.glUniform1f(cfProg.getUniformLocation("uScale"), kenBurnsScale)
        GLES20.glUniform2f(
            cfProg.getUniformLocation("uViewportSize"),
            viewportWidth.toFloat(),
            viewportHeight.toFloat()
        )
        GLES20.glUniform2f(cfProg.getUniformLocation("uPrevImageSize"), prevImgW, prevImgH)
        GLES20.glUniform2f(cfProg.getUniformLocation("uCurrImageSize"), currImgW, currImgH)
        drawFullscreenQuad(cfProg)

        // Pass 2A & 2B: Two-layer separable box blur controlled by params.blurRadiusPx + launch backdrop blur
        val effectiveBlurRadius = params.blurRadiusPx + (launchState?.bgExtraBlurPx ?: 0f)
        if (effectiveBlurRadius > 0.1f) {
            bProg.use()
            val texelLoc = bProg.getUniformLocation("uTexelSize")
            val dirLoc = bProg.getUniformLocation("uDirection")
            val radiusLoc = bProg.getUniformLocation("uBlurRadius")

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurHFbo)
            GLES20.glViewport(0, 0, blurWidth, blurHeight)
            bindTextureUnit(0, sharpTex)
            GLES20.glUniform2f(texelLoc, 1f / blurWidth.toFloat(), 1f / blurHeight.toFloat())
            GLES20.glUniform2f(dirLoc, 1f, 0f)
            GLES20.glUniform1f(radiusLoc, effectiveBlurRadius)
            drawFullscreenQuad(bProg)

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurVFbo)
            GLES20.glViewport(0, 0, blurWidth, blurHeight)
            bindTextureUnit(0, blurHTex)
            GLES20.glUniform2f(texelLoc, 1f / blurWidth.toFloat(), 1f / blurHeight.toFloat())
            GLES20.glUniform2f(dirLoc, 0f, 1f)
            GLES20.glUniform1f(radiusLoc, effectiveBlurRadius)
            drawFullscreenQuad(bProg)
        }

        val blurTextureId = if (effectiveBlurRadius > 0.1f) blurVTex else sharpTex
        val blurMix = (effectiveBlurRadius / 2.5f).coerceIn(0f, 1f)

        // Blit wallpaper background to the main framebuffer (or the intro scene FBO while revealing)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, if (revealActive) introSceneFbo else 0)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        blProg.use()
        bindTextureUnit(0, sharpTex)
        bindTextureUnit(1, blurTextureId)
        GLES20.glUniform1f(blProg.getUniformLocation("uBgBlurMix"), launchState?.bgBlurProgress ?: 0f)
        GLES20.glUniform1f(blProg.getUniformLocation("uBgDim"), launchState?.bgDarken ?: 0f)
        drawFullscreenQuad(blProg)

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        // Wallpaper bottom scrim: black gradient rising from the bottom quarter, behind all UI.
        if (params.bottomScrimAlpha > 0.002f) {
            scrimProgram?.let { sp ->
                sp.use()
                GLES20.glUniform1f(
                    sp.getUniformLocation("uAlpha"),
                    params.bottomScrimAlpha.coerceIn(0f, 1f)
                )
                GLES20.glUniform1f(sp.getUniformLocation("uBandFraction"), 0.25f)
                drawFullscreenQuad(sp)
            }
        }

        val dockAlpha = launchState?.dockAlpha ?: 1f
        val dockOffsetY = launchState?.dockOffsetY ?: 0f
        val clockAlpha = launchState?.clockAlpha ?: 1f
        val clockOffsetX = launchState?.clockOffsetX ?: 0f
        val topButtonsAlpha = launchState?.topButtonsAlpha ?: 1f
        val topButtonsOffsetX = launchState?.topButtonsOffsetX ?: 0f

        // 3.0 Draw the SINGLE traveling Liquid Glass lens sliding smoothly under/around the focused element
        val travelingGlass = layout.travelingGlass
        if (travelingGlass != null && !snap.isSettingsOpen && dockAlpha > 0.02f) {
            drawGlassRect(
                program = gProg,
                rect = offsetRect(travelingGlass.rect, 0f, dockOffsetY),
                cornerRadiusPx = travelingGlass.cornerRadiusPx,
                focusBoost = travelingGlass.focusBoost * dockAlpha,
                tintColor = travelingGlass.tintColor,
                opacityOverride = 0f,
                motionDirX = travelingGlass.motionDirX,
                motionDirY = travelingGlass.motionDirY,
                stretchAlong = travelingGlass.stretchAlong,
                stretchOrtho = travelingGlass.stretchOrtho,
                motionBlurPx = travelingGlass.motionBlurPx,
                sharpTextureId = sharpTex,
                blurredTextureId = blurTextureId,
                blurMix = blurMix,
                params = params
            )
        }

        // 3.1 Top-left Clock & Date text (slides left & fades out when launching an app)
        if (clockAlpha > 0.01f) {
            val clockTex = textureAtlas.getOrUpdateClockTexture(
                timeText = snap.clock.timeText,
                periodText = snap.clock.periodText,
                dateText = snap.clock.dateText,
                subtitleText = snap.wallpaperSubtitle,
                widthPx = layout.clockCard.baseRect.width().toInt(),
                heightPx = layout.clockCard.baseRect.height().toInt()
            )
            drawTexturedRect(
                program = tProg,
                texId = clockTex.texId,
                rect = offsetRect(layout.clockCard.scaledRect, clockOffsetX, 0f),
                cornerRadiusPx = 0f,
                alpha = clockAlpha,
                useRoundedClip = false,
                showThinRim = false,
                focusBoost = 0f,
                blurredTextureId = blurTextureId
            )
        }

        // 3.2 Top-right control pills content (slides right & fades out when launching an app)
        if (topButtonsAlpha > 0.01f) {
            for ((spec, card) in layout.topButtons) {
                val contentTex = textureAtlas.getOrCreatePillContent(
                    key = spec.id,
                    icon = spec.icon,
                    text = spec.label,
                    accentColor = spec.accentColorInt,
                    widthPx = card.baseRect.width().toInt(),
                    heightPx = card.baseRect.height().toInt()
                )
                drawTexturedRect(
                    program = tProg,
                    texId = contentTex.texId,
                    rect = offsetRect(card.scaledRect, topButtonsOffsetX, 0f),
                    cornerRadiusPx = 0f,
                    alpha = (0.85f + 0.15f * card.focusProgress) * topButtonsAlpha,
                    useRoundedClip = false,
                    showThinRim = false,
                    focusBoost = 0f,
                    blurredTextureId = blurTextureId
                )
            }
        }

        // 3.3 Bottom App Banner Dock (slides down & fades out when launching; selected app is rendered in 3D Hero pass)
        val vw = viewportWidth.toFloat()
        val dockBlurPx = layout.dockMotionBlurPx
        if (dockAlpha > 0.01f) {
            for ((app, card) in layout.appCards) {
                if (launchState != null && app.packageName == launchState.app.packageName) continue
                val cardRect = offsetRect(card.scaledRect, 0f, dockOffsetY)
                if (cardRect.right < -20f || cardRect.left > vw + 20f) continue

                val bannerStepUvX = if (dockBlurPx > 0.25f) {
                    (dockBlurPx * 0.45f) / cardRect.width().coerceAtLeast(1f)
                } else {
                    0f
                }

                if (app.hasManifestBanner && app.bannerDrawable != null) {
                    val bannerTex = textureAtlas.getOrCreateAppBanner(app.packageName, app.bannerDrawable)
                    drawTexturedRect(
                        program = tProg,
                        texId = bannerTex.texId,
                        rect = cardRect,
                        cornerRadiusPx = card.cornerRadiusPx,
                        alpha = (0.86f + 0.14f * card.focusProgress) * dockAlpha,
                        useRoundedClip = true,
                        showThinRim = false,
                        focusBoost = card.focusProgress,
                        blurredTextureId = blurTextureId,
                        motionStepUvX = bannerStepUvX
                    )
                } else {
                    val iconTex = textureAtlas.getOrCreateAppIcon(app.packageName, app.iconDrawable)
                    val iconSize = (cardRect.height() * 0.68f).coerceAtLeast(28f * density)
                    val cx = cardRect.centerX()
                    val cy = cardRect.centerY()
                    val iconRect = RectF(cx - iconSize * 0.5f, cy - iconSize * 0.5f, cx + iconSize * 0.5f, cy + iconSize * 0.5f)
                    val iconStepUvX = if (dockBlurPx > 0.25f) {
                        (dockBlurPx * 0.45f) / iconRect.width().coerceAtLeast(1f)
                    } else {
                        0f
                    }
                    drawTexturedRect(
                        program = tProg,
                        texId = iconTex.texId,
                        rect = iconRect,
                        cornerRadiusPx = 0f,
                        alpha = (0.88f + 0.12f * card.focusProgress) * dockAlpha,
                        useRoundedClip = false,
                        showThinRim = false,
                        focusBoost = 0f,
                        blurredTextureId = blurTextureId,
                        motionStepUvX = iconStepUvX
                    )
                }

                if (app.isPinned) {
                    val pinBgSize = 18f * density
                    val pad = 6f * density
                    val pinBgRect = RectF(
                        cardRect.left + pad,
                        cardRect.top + pad,
                        cardRect.left + pad + pinBgSize,
                        cardRect.top + pad + pinBgSize
                    )
                    val pinTex = textureAtlas.getOrCreateIcon(GlIconKind.PIN, 32, 0xFFFBBF24.toInt())
                    drawTexturedRect(
                        program = tProg,
                        texId = pinTex.texId,
                        rect = pinBgRect,
                        cornerRadiusPx = 0f,
                        alpha = dockAlpha,
                        useRoundedClip = false,
                        showThinRim = false,
                        focusBoost = 0f,
                        blurredTextureId = blurTextureId
                    )
                }

                val labelW = card.baseRect.width()
                val labelH = 18f * density
                val labelTop = cardRect.bottom + 5f * density
                val labelRect = RectF(
                    cardRect.centerX() - labelW * 0.5f,
                    labelTop,
                    cardRect.centerX() + labelW * 0.5f,
                    labelTop + labelH
                )
                val labelTex = textureAtlas.getOrCreateAppLabel(
                    app.packageName,
                    app.label,
                    labelW.toInt(),
                    labelH.toInt()
                )
                drawTexturedRect(
                    program = tProg,
                    texId = labelTex.texId,
                    rect = labelRect,
                    cornerRadiusPx = 0f,
                    alpha = (0.78f + 0.22f * card.focusProgress) * dockAlpha,
                    useRoundedClip = false,
                    showThinRim = false,
                    focusBoost = 0f,
                    blurredTextureId = blurTextureId,
                    motionStepUvX = if (dockBlurPx > 0.25f) (dockBlurPx * 0.45f) / labelRect.width().coerceAtLeast(1f) else 0f
                )
            }
        }

        // 3.4 Edit mode floating glass action badges
        if (dockAlpha > 0.02f) {
            for (badge in layout.editBadges) {
                val badgeRect = offsetRect(badge.rect, 0f, dockOffsetY)
                drawGlassRect(
                    program = gProg,
                    rect = badgeRect,
                    cornerRadiusPx = badgeRect.height() * 0.5f,
                    focusBoost = 0.5f * dockAlpha,
                    tintColor = Color(0xFF070B14),
                    opacityOverride = 0.55f * dockAlpha,
                    sharpTextureId = sharpTex,
                    blurredTextureId = blurTextureId,
                    blurMix = blurMix,
                    params = params
                )
                val iconTex = textureAtlas.getOrCreateIcon(badge.kind, 40, badge.colorInt)
                drawTexturedRect(
                    program = tProg,
                    texId = iconTex.texId,
                    rect = scaleRect(badgeRect, 0.64f),
                    cornerRadiusPx = 0f,
                    alpha = dockAlpha,
                    useRoundedClip = false,
                    showThinRim = false,
                    focusBoost = 0f,
                    blurredTextureId = blurTextureId
                )
            }
        }

        // 3.5 Status / Edit hint pill
        val statusRect = layout.statusPillRect
        val statusText = layout.statusText
        if (statusRect != null && statusText != null && dockAlpha > 0.02f) {
            val shiftedStatusRect = offsetRect(statusRect, 0f, dockOffsetY)
            drawGlassRect(
                program = gProg,
                rect = shiftedStatusRect,
                cornerRadiusPx = shiftedStatusRect.height() * 0.5f,
                focusBoost = 0f,
                tintColor = Color(0xFF0E162B),
                opacityOverride = null,
                sharpTextureId = sharpTex,
                blurredTextureId = blurTextureId,
                blurMix = blurMix,
                params = params
            )
            val hintTex = textureAtlas.getOrUpdateHintTexture(
                text = statusText,
                textColor = if (snap.isEditMode) 0xFFFBBF24.toInt() else 0xFFF8FAFC.toInt(),
                widthPx = shiftedStatusRect.width().toInt(),
                heightPx = shiftedStatusRect.height().toInt()
            )
            drawTexturedRect(
                program = tProg,
                texId = hintTex.texId,
                rect = shiftedStatusRect,
                cornerRadiusPx = 0f,
                alpha = dockAlpha,
                useRoundedClip = false,
                showThinRim = false,
                focusBoost = 0f,
                blurredTextureId = blurTextureId
            )
        }

        // 3.6 App Launch Transition Hero Pass (360-deg Y-axis spin banner on left + enlarged title & loading spinner on right)
        if (launchState != null) {
            val heroBannerTex = textureAtlas.getOrCreateLaunchHeroBanner(
                packageName = launchState.app.packageName,
                bannerDrawable = launchState.app.bannerDrawable,
                iconDrawable = launchState.app.iconDrawable,
                hasManifestBanner = launchState.app.hasManifestBanner
            )
            val depthShade = 0.78f + 0.22f * abs(cos(launchState.heroBannerRotYRad))
            drawTexturedRect(
                program = tProg,
                texId = heroBannerTex.texId,
                rect = launchState.heroBannerRect,
                cornerRadiusPx = launchState.heroBannerCornerRadiusPx,
                alpha = 1f,
                useRoundedClip = true,
                showThinRim = true,
                focusBoost = 0.9f,
                blurredTextureId = blurTextureId,
                rotYRad = launchState.heroBannerRotYRad,
                depthShade = depthShade
            )

            val heroTitleTex = textureAtlas.getOrCreateHeroAppTitle(
                packageName = launchState.app.packageName,
                label = launchState.app.label,
                widthPx = launchState.heroTitleTargetW,
                heightPx = launchState.heroTitleTargetH
            )
            drawTexturedRect(
                program = tProg,
                texId = heroTitleTex.texId,
                rect = launchState.heroTitleRect,
                cornerRadiusPx = 0f,
                alpha = launchState.heroTitleAlpha,
                useRoundedClip = false,
                showThinRim = false,
                focusBoost = 0f,
                blurredTextureId = blurTextureId
            )

            if (launchState.statusRowAlpha > 0.01f) {
                val spinnerTex = textureAtlas.getOrCreateIcon(GlIconKind.SPINNER, 64, 0xFF5CE1E6.toInt())
                drawTexturedRect(
                    program = tProg,
                    texId = spinnerTex.texId,
                    rect = launchState.spinnerRect,
                    cornerRadiusPx = 0f,
                    alpha = launchState.statusRowAlpha,
                    useRoundedClip = false,
                    showThinRim = false,
                    focusBoost = 0f,
                    blurredTextureId = blurTextureId,
                    rotZRad = launchState.spinnerRotZRad
                )

                val launchingTextTex = textureAtlas.getOrCreateLaunchingStatusText(
                    text = "正在启动",
                    widthPx = launchState.statusTextRect.width().toInt(),
                    heightPx = launchState.statusTextRect.height().toInt()
                )
                drawTexturedRect(
                    program = tProg,
                    texId = launchingTextTex.texId,
                    rect = launchState.statusTextRect,
                    cornerRadiusPx = 0f,
                    alpha = launchState.statusRowAlpha,
                    useRoundedClip = false,
                    showThinRim = false,
                    focusBoost = 0f,
                    blurredTextureId = blurTextureId
                )
            }
        }

        // Pass 4: Settings modal dim + live Settings glass sheet when open
        if (params.isSettingsOpen) {
            drawDimOverlay(dProg)
            val modalRegions = regionRegistry.snapshotSorted().filter { it.layer >= 2 }
            for (region in modalRegions) {
                drawGlassRect(
                    program = gProg,
                    rect = RectF(region.left, region.top, region.right, region.bottom),
                    cornerRadiusPx = region.cornerRadiusPx,
                    focusBoost = region.focusBoost,
                    tintColor = region.tintColor,
                    opacityOverride = region.opacityOverride,
                    sharpTextureId = sharpTex,
                    blurredTextureId = blurTextureId,
                    blurMix = blurMix,
                    params = params
                )
            }
        }

        GLES20.glDisable(GLES20.GL_BLEND)

        // Intro reveal composite: black outside the streaked silhouette, refracted scene inside.
        if (revealActive) {
            val request = revealRequest
            val prog = introCompositeProgram
            if (request != null && prog != null) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
                prog.use()
                bindTextureUnit(0, introSceneTex)
                bindTextureUnit(1, introMaskTex)
                GLES20.glUniform2f(
                    prog.getUniformLocation("uViewport"),
                    viewportWidth.toFloat(),
                    viewportHeight.toFloat()
                )
                GLES20.glUniform2f(
                    prog.getUniformLocation("uCompSize"),
                    request.compWidth,
                    request.compHeight
                )
                GLES20.glUniform2f(
                    prog.getUniformLocation("uViewCenterTop"),
                    request.viewCenterX,
                    request.viewCenterY
                )
                GLES20.glUniform2f(
                    prog.getUniformLocation("uMaskTexel"),
                    1f / introMaskWidth.toFloat(),
                    1f / introMaskHeight.toFloat()
                )
                GLES20.glUniform1f(prog.getUniformLocation("uCompScale"), request.compScale)
                GLES20.glUniform1f(prog.getUniformLocation("uZoomStep"), request.zoomStep)
                GLES20.glUniform1f(prog.getUniformLocation("uZoomBlurPx"), request.zoomBlurPx)
                GLES20.glUniform1f(prog.getUniformLocation("uQuality"), request.quality.toFloat())
                GLES20.glUniform1f(
                    prog.getUniformLocation("uIorDelta"),
                    (params.refractiveIndex - 1f).coerceIn(0f, 1f)
                )
                GLES20.glUniform1f(
                    prog.getUniformLocation("uDispersion"),
                    params.dispersionStrength.coerceIn(0f, 1f)
                )
                GLES20.glUniform1f(
                    prog.getUniformLocation("uSpherical"),
                    params.sphericalStrength.coerceIn(0f, 1f)
                )
                drawFullscreenQuad(prog)
                veilAckPending = true
            }
        }

        if (!notifiedDesktopReady && (hasCurrTex || snap.wallpaperCount == 0)) {
            notifiedDesktopReady = true
            onFirstDesktopFrameRendered?.invoke()
        }
    }

    private fun drawGlassRect(
        program: GlShaderProgram,
        rect: RectF,
        cornerRadiusPx: Float,
        focusBoost: Float,
        tintColor: Color,
        opacityOverride: Float?,
        motionDirX: Float = 1f,
        motionDirY: Float = 0f,
        stretchAlong: Float = 1f,
        stretchOrtho: Float = 1f,
        motionBlurPx: Float = 0f,
        sharpTextureId: Int,
        blurredTextureId: Int,
        blurMix: Float,
        params: GlassRenderParams
    ) {
        val vw = viewportWidth.toFloat()
        val vh = viewportHeight.toFloat()
        val glLeft = rect.left
        val glRight = rect.right
        val glBottom = vh - rect.bottom
        val glTop = vh - rect.top

        val centerX = (glLeft + glRight) * 0.5f
        val centerY = (glBottom + glTop) * 0.5f
        val halfW = (glRight - glLeft) * 0.5f
        val halfH = (glTop - glBottom) * 0.5f
        if (halfW <= 1f || halfH <= 1f) return

        // Tight AABB for the velocity-deformed rectangle + motion-blur edge feather padding
        val a11 = motionDirX * motionDirX * stretchAlong + motionDirY * motionDirY * stretchOrtho
        val a12 = motionDirX * motionDirY * (stretchAlong - stretchOrtho)
        val a22 = motionDirY * motionDirY * stretchAlong + motionDirX * motionDirX * stretchOrtho
        val featherPadX = abs(motionDirX) * motionBlurPx * 0.45f + 4f
        val featherPadY = abs(motionDirY) * motionBlurPx * 0.45f + 4f
        val boundHalfW = abs(a11) * halfW + abs(a12) * halfH + featherPadX
        val boundHalfH = abs(a12) * halfW + abs(a22) * halfH + featherPadY

        setQuadNdcBounds(
            centerX - boundHalfW,
            centerY - boundHalfH,
            centerX + boundHalfW,
            centerY + boundHalfH,
            vw,
            vh
        )

        program.use()
        bindTextureUnit(0, sharpTextureId)
        bindTextureUnit(1, blurredTextureId)

        GLES20.glUniform2f(program.getUniformLocation("uResolution"), vw, vh)
        GLES20.glUniform2f(program.getUniformLocation("uCardCenter"), centerX, centerY)
        GLES20.glUniform2f(program.getUniformLocation("uHalfSize"), halfW, halfH)
        GLES20.glUniform1f(program.getUniformLocation("uCornerRadius"), cornerRadiusPx)

        val effectiveTintOpacity = (opacityOverride ?: 0f).coerceIn(0f, 0.90f)
        GLES20.glUniform1f(program.getUniformLocation("uTintOpacity"), effectiveTintOpacity)
        GLES20.glUniform1f(program.getUniformLocation("uBlurMix"), blurMix)
        GLES20.glUniform1f(program.getUniformLocation("uSphericalStrength"), params.sphericalStrength.coerceIn(0f, 1f))
        GLES20.glUniform1f(program.getUniformLocation("uRefractiveIndex"), params.refractiveIndex.coerceIn(1f, 2f))
        GLES20.glUniform1f(program.getUniformLocation("uDispersionStrength"), params.dispersionStrength.coerceIn(0f, 1f))
        GLES20.glUniform1f(program.getUniformLocation("uBrightnessBias"), params.brightnessBias.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform1f(program.getUniformLocation("uNoiseStrength"), params.noiseStrength.coerceIn(0f, 1f))
        GLES20.glUniform1f(program.getUniformLocation("uRadialBlurStrength"), params.edgeRadialBlur.coerceIn(0f, 1f))
        GLES20.glUniform1f(program.getUniformLocation("uFocusBoost"), focusBoost)
        GLES20.glUniform4f(
            program.getUniformLocation("uTintColor"),
            tintColor.red,
            tintColor.green,
            tintColor.blue,
            tintColor.alpha
        )
        GLES20.glUniform2f(program.getUniformLocation("uMotionDir"), motionDirX, motionDirY)
        GLES20.glUniform1f(program.getUniformLocation("uStretchAlong"), stretchAlong)
        GLES20.glUniform1f(program.getUniformLocation("uStretchOrtho"), stretchOrtho)
        GLES20.glUniform1f(program.getUniformLocation("uMotionBlurPx"), motionBlurPx)

        val posLoc = program.getAttribLocation("aPosition")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, quadPosBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
    }

    private fun drawTexturedRect(
        program: GlShaderProgram,
        texId: Int,
        rect: RectF,
        cornerRadiusPx: Float,
        alpha: Float,
        useRoundedClip: Boolean,
        showThinRim: Boolean,
        focusBoost: Float,
        blurredTextureId: Int,
        motionStepUvX: Float = 0f,
        motionStepUvY: Float = 0f,
        rotYRad: Float = 0f,
        rotZRad: Float = 0f,
        depthShade: Float = 1f
    ) {
        val vw = viewportWidth.toFloat()
        val vh = viewportHeight.toFloat()
        val glLeft = rect.left
        val glRight = rect.right
        val glBottom = vh - rect.bottom
        val glTop = vh - rect.top
        if (glRight <= glLeft || glTop <= glBottom) return

        setQuadNdcBounds(glLeft, glBottom, glRight, glTop, vw, vh)

        program.use()
        bindTextureUnit(0, texId)
        bindTextureUnit(1, blurredTextureId)

        GLES20.glUniform2f(program.getUniformLocation("uResolution"), vw, vh)
        GLES20.glUniform2f(
            program.getUniformLocation("uCardCenter"),
            (glLeft + glRight) * 0.5f,
            (glBottom + glTop) * 0.5f
        )
        GLES20.glUniform2f(
            program.getUniformLocation("uHalfSize"),
            (glRight - glLeft) * 0.5f,
            (glTop - glBottom) * 0.5f
        )
        GLES20.glUniform1f(program.getUniformLocation("uCornerRadius"), cornerRadiusPx)
        GLES20.glUniform1f(program.getUniformLocation("uAlpha"), alpha)
        GLES20.glUniform1f(program.getUniformLocation("uUseRoundedClip"), if (useRoundedClip) 1f else 0f)
        GLES20.glUniform1f(program.getUniformLocation("uShowThinRim"), if (showThinRim) 1f else 0f)
        GLES20.glUniform1f(program.getUniformLocation("uFocusBoost"), focusBoost)
        GLES20.glUniform2f(program.getUniformLocation("uMotionStepUv"), motionStepUvX, motionStepUvY)
        GLES20.glUniform1f(program.getUniformLocation("uRotY"), rotYRad)
        GLES20.glUniform1f(program.getUniformLocation("uRotZ"), rotZRad)
        GLES20.glUniform1f(program.getUniformLocation("uDepthShade"), depthShade)

        val posLoc = program.getAttribLocation("aPosition")
        val texLoc = program.getAttribLocation("aTexCoord")
        quadTexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, quadPosBuffer)
        GLES20.glEnableVertexAttribArray(texLoc)
        GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 0, quadTexBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(texLoc)
    }

    private fun drawDimOverlay(program: GlShaderProgram) {
        program.use()
        GLES20.glUniform4f(program.getUniformLocation("uColor"), 0.027f, 0.043f, 0.078f, 0.52f)
        quadPosArray[0] = -1f; quadPosArray[1] = -1f
        quadPosArray[2] = 1f; quadPosArray[3] = -1f
        quadPosArray[4] = -1f; quadPosArray[5] = 1f
        quadPosArray[6] = 1f; quadPosArray[7] = 1f
        quadPosBuffer.position(0)
        quadPosBuffer.put(quadPosArray)
        quadPosBuffer.position(0)
        val posLoc = program.getAttribLocation("aPosition")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, quadPosBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
    }

    private fun setQuadNdcBounds(left: Float, bottom: Float, right: Float, top: Float, vw: Float, vh: Float) {
        val ndcLeft = (left / vw) * 2f - 1f
        val ndcRight = (right / vw) * 2f - 1f
        val ndcBottom = (bottom / vh) * 2f - 1f
        val ndcTop = (top / vh) * 2f - 1f
        quadPosArray[0] = ndcLeft; quadPosArray[1] = ndcBottom
        quadPosArray[2] = ndcRight; quadPosArray[3] = ndcBottom
        quadPosArray[4] = ndcLeft; quadPosArray[5] = ndcTop
        quadPosArray[6] = ndcRight; quadPosArray[7] = ndcTop
        quadPosBuffer.position(0)
        quadPosBuffer.put(quadPosArray)
        quadPosBuffer.position(0)
    }

    private fun uploadPendingWallpaperIfAny() {
        val bmp = pendingBitmap ?: return
        val newId = pendingWallpaperId ?: return
        pendingBitmap = null
        pendingWallpaperId = null
        if (bmp.isRecycled) return

        if (hasCurrTex) {
            val swap = prevTexId
            prevTexId = currTexId
            currTexId = swap
            prevImgW = currImgW
            prevImgH = currImgH
            hasPrevTex = true
        }

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, currTexId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        currImgW = bmp.width.toFloat().coerceAtLeast(1f)
        currImgH = bmp.height.toFloat().coerceAtLeast(1f)
        hasCurrTex = true
        currentWallpaperId = newId
        crossfadeStartMs = SystemClock.uptimeMillis()
    }

    private fun drawFullscreenQuad(program: GlShaderProgram) {
        val posLoc = program.getAttribLocation("aPosition")
        val texLoc = program.getAttribLocation("aTexCoord")
        fullscreenPosBuffer.position(0)
        fullscreenTexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, fullscreenPosBuffer)
        if (texLoc >= 0) {
            GLES20.glEnableVertexAttribArray(texLoc)
            GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 0, fullscreenTexBuffer)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
        if (texLoc >= 0) GLES20.glDisableVertexAttribArray(texLoc)
    }

    private fun bindTextureUnit(unitIndex: Int, textureId: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unitIndex)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
    }

    private fun configureLinearTexture(texId: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun createFbo(width: Int, height: Int): Pair<Int, Int> {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES20.glGenFramebuffers(1, fbos, 0)
        GLES20.glGenTextures(1, texs, 0)
        configureLinearTexture(texs[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbos[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texs[0], 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return fbos[0] to texs[0]
    }

    private fun deleteFbos() {
        val fbos = intArrayOf(sharpFbo, blurHFbo, blurVFbo).filter { it != 0 }.toIntArray()
        val texs = intArrayOf(sharpTex, blurHTex, blurVTex).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos, 0)
        if (texs.isNotEmpty()) GLES20.glDeleteTextures(texs.size, texs, 0)
        sharpFbo = 0; sharpTex = 0
        blurHFbo = 0; blurHTex = 0
        blurVFbo = 0; blurVTex = 0
        deleteIntroSceneFbo()
    }

    private fun deleteIntroSceneFbo() {
        if (introSceneFbo != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(introSceneFbo), 0)
            introSceneFbo = 0
        }
        if (introSceneTex != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(introSceneTex), 0)
            introSceneTex = 0
        }
    }

    private fun uploadIntroMask(bitmap: Bitmap) {
        if (introMaskTex == 0) {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            introMaskTex = textures[0]
            configureLinearTexture(introMaskTex)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, introMaskTex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        introMaskWidth = bitmap.width
        introMaskHeight = bitmap.height
    }

    private fun scaleRect(src: RectF, scale: Float): RectF {
        val cx = src.centerX()
        val cy = src.centerY()
        val hw = src.width() * 0.5f * scale
        val hh = src.height() * 0.5f * scale
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    private fun offsetRect(src: RectF, dx: Float, dy: Float): RectF {
        if (dx == 0f && dy == 0f) return src
        return RectF(src.left + dx, src.top + dy, src.right + dx, src.bottom + dy)
    }

    companion object {
        private const val TAG = "LiquidGlassRenderer"
    }
}

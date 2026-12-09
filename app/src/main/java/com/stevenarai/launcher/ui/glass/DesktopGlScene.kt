package com.stevenarai.launcher.ui.glass

import android.graphics.RectF
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import com.stevenarai.launcher.data.model.LauncherApp
import com.stevenarai.launcher.ui.viewmodel.ClockDisplay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

data class DesktopSceneSnapshot(
    val apps: List<LauncherApp> = emptyList(),
    val clock: ClockDisplay = ClockDisplay(),
    val wallpaperSubtitle: String = "",
    val slideshowEnabled: Boolean = true,
    val wallpaperCount: Int = 0,
    val isEditMode: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val statusMessage: String? = null,
    val launchingApp: LauncherApp? = null
)

interface DesktopActionCallbacks {
    fun onLaunchApp(app: LauncherApp)
    fun onToggle24hClock()
    fun onToggleSlideshow()
    fun onNextWallpaper()
    fun onPreviousWallpaper()
    fun onToggleEditMode()
    fun onExitEditMode()
    fun onOpenSettings()
    fun onMoveApp(packageName: String, delta: Int)
    fun onTogglePinApp(packageName: String)
    fun onToggleHideApp(packageName: String)
    fun onPlayMoveSfx() {}
    fun onPlayEnterSfx() {}
    fun onPlayLaunchSfx() {}
    fun onCancelLaunch() {}
}

enum class FocusRow {
    TOP_ROW,
    BOTTOM_DOCK
}

data class PositionedCard(
    val id: String,
    val baseRect: RectF,
    val scaledRect: RectF,
    val cornerRadiusPx: Float,
    val focusProgress: Float,
    val tintColor: Color
)

data class TravelingGlassState(
    val rect: RectF,
    val cornerRadiusPx: Float,
    val focusBoost: Float,
    val tintColor: Color,
    val motionDirX: Float = 1f,
    val motionDirY: Float = 0f,
    val stretchAlong: Float = 1f,
    val stretchOrtho: Float = 1f,
    val motionBlurPx: Float = 0f
)

data class EditBadgeNode(
    val actionId: String,
    val kind: GlIconKind,
    val colorInt: Int,
    val rect: RectF
)

data class LaunchTransitionState(
    val app: LauncherApp,
    val elapsedSec: Float,
    val bgDarken: Float,
    val bgZoomExtra: Float,
    val bgBlurProgress: Float,
    val bgExtraBlurPx: Float,
    val clockOffsetX: Float,
    val clockAlpha: Float,
    val topButtonsOffsetX: Float,
    val topButtonsAlpha: Float,
    val dockOffsetY: Float,
    val dockAlpha: Float,
    val heroBannerRect: RectF,
    val heroBannerCornerRadiusPx: Float,
    val heroBannerRotYRad: Float,
    val heroTitleTargetW: Int,
    val heroTitleTargetH: Int,
    val heroTitleRect: RectF,
    val heroTitleAlpha: Float,
    val statusRowAlpha: Float,
    val spinnerRect: RectF,
    val spinnerRotZRad: Float,
    val statusTextRect: RectF
)

data class ComputedDesktopLayout(
    val clockCard: PositionedCard,
    val topButtons: List<Pair<TopButtonSpec, PositionedCard>>,
    val appCards: List<Pair<LauncherApp, PositionedCard>>,
    val travelingGlass: TravelingGlassState?,
    val dockMotionBlurPx: Float,
    val editBadges: List<EditBadgeNode>,
    val statusPillRect: RectF?,
    val statusText: String?,
    val bottomHintRect: RectF,
    val launchTransition: LaunchTransitionState? = null
)

data class TopButtonSpec(
    val id: String,
    val icon: GlIconKind,
    val label: String?,
    val accentColorInt: Int,
    val tintColor: Color,
    val widthDp: Float
)

class DesktopGlScene(
    private val density: Float,
    private val callbacks: DesktopActionCallbacks
) {
    @Volatile
    var snapshot: DesktopSceneSnapshot = DesktopSceneSnapshot()

    @Volatile
    private var focusRow: FocusRow = FocusRow.BOTTOM_DOCK

    @Volatile
    private var topFocusIndex: Int = 0

    @Volatile
    private var bottomFocusIndex: Int = 0

    @Volatile
    private var focusedPackageName: String? = null

    private val focusProgressMap = HashMap<String, Float>()
    private var glassInitialized = false
    private var glassCenterX = 0f
    private var glassCenterY = 0f
    private var glassHalfW = 0f
    private var glassHalfH = 0f
    private var glassVelX = 0f
    private var glassVelY = 0f
    private var glassHalfWVel = 0f
    private var glassHalfHVel = 0f
    private var motionDirX = 1f
    private var motionDirY = 0f
    private var smoothStrain = 0f
    private var tugOffsetX = 0f
    private var tugOffsetY = 0f
    private var tugVelX = 0f
    private var tugVelY = 0f
    private var currentGlassRadius: Float = 0f
    private var currentGlassTint: Color = Color(0xFF0E162B)
    private var activeLaunchPkg: String? = null
    private var launchElapsedSec: Float = 0f
    private var launchRetreatEma: Float = 0f
    private var launchBgEma: Float = 0f
    private var launchFlightEma: Float = 0f
    private var launchSpinEma: Float = 0f
    private var launchStatusEma: Float = 0f
    private var launchStartCardRect: RectF? = null
    private var launchStartLabelRect: RectF? = null

    @Volatile
    private var dockScrollPx = 0f

    @Volatile
    private var targetDockScrollPx = 0f

    @Volatile
    private var maxDockScrollPx = 0f

    @Volatile
    private var isDraggingDock = false
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var lastTouchX = 0f
    private var touchMoved = false

    @Volatile
    private var lastViewportW = 1280f

    @Volatile
    private var lastViewportH = 720f

    @Volatile
    private var lastLayout: ComputedDesktopLayout? = null

    private fun dp(value: Float): Float = value * density

    fun stepAndBuildLayout(vw: Float, vh: Float, dtSeconds: Float): ComputedDesktopLayout {
        lastViewportW = vw
        lastViewportH = vh
        val snap = snapshot

        val safeApps = snap.apps
        if (safeApps.isNotEmpty()) {
            val byPkg = focusedPackageName?.let { pkg -> safeApps.indexOfFirst { it.packageName == pkg } } ?: -1
            if (byPkg >= 0) {
                bottomFocusIndex = byPkg
            } else {
                bottomFocusIndex = bottomFocusIndex.coerceIn(0, safeApps.lastIndex)
                focusedPackageName = safeApps[bottomFocusIndex].packageName
            }
        } else {
            bottomFocusIndex = 0
            focusedPackageName = null
        }

        val topSpecs = buildTopSpecs(snap)
        topFocusIndex = topFocusIndex.coerceIn(0, (topSpecs.size - 1).coerceAtLeast(0))

        val focusedId = when {
            snap.isSettingsOpen -> ""
            snap.launchingApp != null -> ""
            focusRow == FocusRow.TOP_ROW -> topSpecs.getOrNull(topFocusIndex)?.id ?: ""
            else -> safeApps.getOrNull(bottomFocusIndex)?.let { "app_${it.packageName}" } ?: ""
        }

        val isCompact = vh / density < 420f
        val marginH = dp(if (isCompact) 20f else 30f)
        val marginV = dp(if (isCompact) 14f else 22f)

        val smoothAlpha = 1f - exp(-16f * dtSeconds.coerceIn(0.001f, 0.05f))
        val activeIds = HashSet<String>(topSpecs.size + safeApps.size + 1)
        topSpecs.forEach { activeIds.add(it.id) }
        safeApps.forEach { activeIds.add("app_${it.packageName}") }

        for (id in activeIds) {
            val target = if (id == focusedId) 1f else 0f
            val prev = focusProgressMap[id] ?: 0f
            focusProgressMap[id] = prev + (target - prev) * smoothAlpha
        }

        val clampedDt = dtSeconds.coerceIn(0.001f, 0.05f)
        stepBoundaryTug(clampedDt)

        val tugCardShiftX = tugOffsetX * 0.28f
        val tugCardShiftY = tugOffsetY * 0.28f

        // Top-left Clock Card
        val clockW = dp(if (isCompact) 224f else 264f)
        val clockH = dp(if (isCompact) 54f else 66f)
        val clockBase = RectF(marginH, marginV, marginH + clockW, marginV + clockH)
        val clockFocus = focusProgressMap["clock"] ?: 0f
        val clockTugged = if (!snap.isSettingsOpen && focusRow == FocusRow.TOP_ROW && topFocusIndex == 0) {
            offsetRect(scaleRectCentered(clockBase, 1f + 0.045f * clockFocus), tugCardShiftX, tugCardShiftY)
        } else {
            scaleRectCentered(clockBase, 1f + 0.045f * clockFocus)
        }
        val clockCard = PositionedCard(
            id = "clock",
            baseRect = clockBase,
            scaledRect = clockTugged,
            cornerRadiusPx = dp(18f),
            focusProgress = clockFocus,
            tintColor = Color(0xFF0E162B)
        )

        // Top-right Buttons (laid out right-to-left)
        val pillH = dp(40f)
        val pillGap = dp(8f)
        var rightCursor = vw - marginH
        val rightSideSpecs = topSpecs.drop(1)
        val tempRight = ArrayList<Pair<TopButtonSpec, PositionedCard>>(rightSideSpecs.size)
        val reversedSpecs = rightSideSpecs.reversed()
        reversedSpecs.forEachIndexed { revIdx, spec ->
            val actualTopIdx = topSpecs.size - 1 - revIdx
            val w = dp(spec.widthDp)
            val base = RectF(rightCursor - w, marginV, rightCursor, marginV + pillH)
            val fp = focusProgressMap[spec.id] ?: 0f
            var scaled = scaleRectCentered(base, 1f + 0.06f * fp)
            if (!snap.isSettingsOpen && focusRow == FocusRow.TOP_ROW && topFocusIndex == actualTopIdx) {
                scaled = offsetRect(scaled, tugCardShiftX, tugCardShiftY)
            }
            tempRight.add(
                spec to PositionedCard(
                    id = spec.id,
                    baseRect = base,
                    scaledRect = scaled,
                    cornerRadiusPx = pillH * 0.5f,
                    focusProgress = fp,
                    tintColor = spec.tintColor
                )
            )
            rightCursor -= (w + pillGap)
        }
        val topPositioned = tempRight.reversed()

        // Bottom App Banners
        val hintH = dp(16f)
        val labelH = dp(18f)
        val labelGap = dp(5f)
        val bannerH = dp(if (isCompact) 66f else 82f)
        val bannerW = bannerH * (16f / 9f)
        val bannerGap = dp(12f)
        val dockBottom = vh - marginV - hintH - dp(4f) - labelH - labelGap
        val dockTop = dockBottom - bannerH

        val totalDockWidth = if (safeApps.isEmpty()) 0f else {
            safeApps.size * bannerW + (safeApps.size - 1) * bannerGap
        }
        val availDockWidth = (vw - marginH * 2f).coerceAtLeast(1f)
        maxDockScrollPx = (totalDockWidth - availDockWidth).coerceAtLeast(0f)

        if (!isDraggingDock && focusRow == FocusRow.BOTTOM_DOCK && safeApps.isNotEmpty()) {
            val itemLeft = bottomFocusIndex * (bannerW + bannerGap)
            val itemRight = itemLeft + bannerW
            val padEdge = dp(24f)
            if (itemLeft - targetDockScrollPx < 0f) {
                targetDockScrollPx = (itemLeft - padEdge).coerceAtLeast(0f)
            } else if (itemRight - targetDockScrollPx > availDockWidth) {
                targetDockScrollPx = (itemRight - availDockWidth + padEdge).coerceAtMost(maxDockScrollPx)
            }
        }
        targetDockScrollPx = targetDockScrollPx.coerceIn(0f, maxDockScrollPx)
        val prevDockScrollPx = dockScrollPx
        dockScrollPx += (targetDockScrollPx - dockScrollPx) * (1f - exp(-12f * dtSeconds.coerceIn(0.001f, 0.05f)))
        val dockVelDpPerSec = abs(dockScrollPx - prevDockScrollPx) / (dtSeconds.coerceIn(0.001f, 0.05f) * density.coerceAtLeast(0.5f))
        val dockMotionBlurPx = ((dockVelDpPerSec / (dockVelDpPerSec + 600f)) * 10f * density).coerceIn(0f, 16f)

        val appCards = ArrayList<Pair<LauncherApp, PositionedCard>>(safeApps.size)
        val editBadges = ArrayList<EditBadgeNode>(4)

        safeApps.forEachIndexed { idx, app ->
            val left = marginH + idx * (bannerW + bannerGap) - dockScrollPx
            val base = RectF(left, dockTop, left + bannerW, dockBottom)
            val id = "app_${app.packageName}"
            val fp = focusProgressMap[id] ?: 0f
            var scaled = scaleRectCentered(base, 1f + 0.08f * fp)
            if (!snap.isSettingsOpen && focusRow == FocusRow.BOTTOM_DOCK && idx == bottomFocusIndex) {
                scaled = offsetRect(scaled, tugCardShiftX, tugCardShiftY)
            }
            appCards.add(
                app to PositionedCard(
                    id = id,
                    baseRect = base,
                    scaledRect = scaled,
                    cornerRadiusPx = dp(14f),
                    focusProgress = fp,
                    tintColor = Color(0xFF0E162B)
                )
            )

            if (snap.isEditMode && focusRow == FocusRow.BOTTOM_DOCK && idx == bottomFocusIndex && !snap.isSettingsOpen) {
                val badgeSize = dp(26f)
                val badgeGap = dp(6f)
                val badgeSpecs = mutableListOf<Pair<String, Pair<GlIconKind, Int>>>()
                val canMoveLeft = idx > 0 && safeApps[idx - 1].isPinned == app.isPinned
                val canMoveRight = idx < safeApps.lastIndex && safeApps[idx + 1].isPinned == app.isPinned
                if (canMoveLeft) badgeSpecs.add("move_left" to (GlIconKind.ARROW_LEFT to 0xFF5CE1E6.toInt()))
                badgeSpecs.add("pin" to (GlIconKind.PIN to if (app.isPinned) 0xFFFBBF24.toInt() else 0xFFF8FAFC.toInt()))
                badgeSpecs.add("hide" to (GlIconKind.HIDE to 0xFFF472B6.toInt()))
                if (canMoveRight) badgeSpecs.add("move_right" to (GlIconKind.ARROW_RIGHT to 0xFF5CE1E6.toInt()))

                val totalBadgeW = badgeSpecs.size * badgeSize + (badgeSpecs.size - 1) * badgeGap
                var bx = scaled.centerX() - totalBadgeW * 0.5f
                val by = scaled.top - badgeSize - dp(8f)
                for ((actionId, iconPair) in badgeSpecs) {
                    editBadges.add(
                        EditBadgeNode(
                            actionId = actionId,
                            kind = iconPair.first,
                            colorInt = iconPair.second,
                            rect = RectF(bx, by, bx + badgeSize, by + badgeSize)
                        )
                    )
                    bx += badgeSize + badgeGap
                }
            }
        }

        // Single Traveling Liquid Glass Lens targeting the currently focused node
        val travelingGlass = computeTravelingGlass(
            clockCard = clockCard,
            topPositioned = topPositioned,
            appCards = appCards,
            dtSeconds = dtSeconds
        )

        val activeStatusText = snap.statusMessage ?: if (snap.isEditMode) {
            "整理模式：左右移动顺序 · 上键置顶 · 下键隐藏 · 返回完成"
        } else {
            null
        }
        val statusPillRect = if (activeStatusText != null) {
            val pillW = dp(420f).coerceAtMost(vw - marginH * 2f)
            val pillHeight = dp(30f)
            val top = dockTop - dp(46f)
            RectF((vw - pillW) * 0.5f, top, (vw + pillW) * 0.5f, top + pillHeight)
        } else {
            null
        }

        val bottomHintRect = RectF(marginH, vh - marginV - hintH, vw - marginH, vh - marginV)

        val launchTransition = computeLaunchTransition(
            snap = snap,
            vw = vw,
            vh = vh,
            marginH = marginH,
            clockCard = clockCard,
            appCards = appCards,
            dtSeconds = clampedDt
        )

        return ComputedDesktopLayout(
            clockCard = clockCard,
            topButtons = topPositioned,
            appCards = appCards,
            travelingGlass = travelingGlass,
            dockMotionBlurPx = dockMotionBlurPx,
            editBadges = editBadges,
            statusPillRect = statusPillRect,
            statusText = activeStatusText,
            bottomHintRect = bottomHintRect,
            launchTransition = launchTransition
        ).also { lastLayout = it }
    }

    private fun computeLaunchTransition(
        snap: DesktopSceneSnapshot,
        vw: Float,
        vh: Float,
        marginH: Float,
        clockCard: PositionedCard,
        appCards: List<Pair<LauncherApp, PositionedCard>>,
        dtSeconds: Float
    ): LaunchTransitionState? {
        val launchingApp = snap.launchingApp
        if (launchingApp == null) {
            activeLaunchPkg = null
            launchElapsedSec = 0f
            launchRetreatEma = 0f
            launchBgEma = 0f
            launchFlightEma = 0f
            launchSpinEma = 0f
            launchStatusEma = 0f
            launchStartCardRect = null
            launchStartLabelRect = null
            return null
        }

        if (activeLaunchPkg != launchingApp.packageName) {
            activeLaunchPkg = launchingApp.packageName
            launchElapsedSec = 0f
            launchRetreatEma = 0f
            launchBgEma = 0f
            launchFlightEma = 0f
            launchSpinEma = 0f
            launchStatusEma = 0f
            val matchedCard = appCards.firstOrNull { it.first.packageName == launchingApp.packageName }?.second
                ?: appCards.getOrNull(bottomFocusIndex)?.second
            if (matchedCard != null) {
                launchStartCardRect = RectF(matchedCard.scaledRect)
                val labelH = dp(18f)
                val labelTop = matchedCard.scaledRect.bottom + dp(5f)
                launchStartLabelRect = RectF(
                    matchedCard.scaledRect.centerX() - matchedCard.baseRect.width() * 0.5f,
                    labelTop,
                    matchedCard.scaledRect.centerX() + matchedCard.baseRect.width() * 0.5f,
                    labelTop + labelH
                )
            } else {
                val fallbackW = dp(146f)
                val fallbackH = dp(82f)
                val cx = vw * 0.5f
                val cy = vh * 0.78f
                launchStartCardRect = RectF(cx - fallbackW * 0.5f, cy - fallbackH * 0.5f, cx + fallbackW * 0.5f, cy + fallbackH * 0.5f)
                launchStartLabelRect = RectF(cx - fallbackW * 0.5f, cy + fallbackH * 0.5f + dp(5f), cx + fallbackW * 0.5f, cy + fallbackH * 0.5f + dp(23f))
            }
        } else {
            launchElapsedSec += dtSeconds
            launchRetreatEma = stepEma(launchRetreatEma, 1f, 7.2f, dtSeconds)
            launchBgEma = stepEma(launchBgEma, 1f, 4.8f, dtSeconds)
            launchFlightEma = stepEma(launchFlightEma, 1f, 5.6f, dtSeconds)
            launchSpinEma = stepEma(launchSpinEma, 1f, 4.6f, dtSeconds)
            val statusTarget = if (launchElapsedSec >= 0.20f) 1f else 0f
            launchStatusEma = stepEma(launchStatusEma, statusTarget, 6.5f, dtSeconds)
        }

        val retreatEase = launchRetreatEma.coerceIn(0f, 1f)
        val bgEase = launchBgEma.coerceIn(0f, 1f)
        val flightEase = launchFlightEma.coerceIn(0f, 1f)
        val spinEase = launchSpinEma.coerceIn(0f, 1f)
        val statusRowAlpha = launchStatusEma.coerceIn(0f, 1f)

        val clockOffsetX = -(clockCard.baseRect.right + dp(52f)) * retreatEase
        val clockAlpha = (1f - retreatEase * 1.15f).coerceIn(0f, 1f)
        val topButtonsOffsetX = dp(460f) * retreatEase
        val topButtonsAlpha = (1f - retreatEase * 1.15f).coerceIn(0f, 1f)
        val dockOffsetY = dp(160f) * retreatEase
        val dockAlpha = (1f - retreatEase * 1.15f).coerceIn(0f, 1f)

        val startCard = launchStartCardRect ?: RectF(vw * 0.42f, vh * 0.72f, vw * 0.58f, vh * 0.85f)
        val targetHeroW = minOf(vw * 0.33f, vh * 0.44f * (16f / 9f)).coerceAtLeast(dp(180f))
        val targetHeroH = targetHeroW * (9f / 16f)
        val targetHeroCx = vw * 0.29f
        val targetHeroCy = vh * 0.50f
        val targetHeroRect = RectF(
            targetHeroCx - targetHeroW * 0.5f,
            targetHeroCy - targetHeroH * 0.5f,
            targetHeroCx + targetHeroW * 0.5f,
            targetHeroCy + targetHeroH * 0.5f
        )
        val heroBannerRect = lerpRect(startCard, targetHeroRect, flightEase)
        val heroBannerCornerRadiusPx = dp(14f) + (dp(20f) - dp(14f)) * flightEase
        val heroBannerRotYRad = (2.0 * Math.PI).toFloat() * spinEase

        val rightColLeft = vw * 0.51f
        val targetTitleW = (vw - rightColLeft - marginH).coerceAtLeast(dp(180f))
        val targetTitleH = (vh * 0.105f).coerceIn(dp(36f), dp(60f))
        val targetTitleTop = vh * 0.50f - targetTitleH * 0.96f
        val targetTitleRect = RectF(
            rightColLeft,
            targetTitleTop,
            rightColLeft + targetTitleW,
            targetTitleTop + targetTitleH
        )
        val startLbl = launchStartLabelRect ?: startCard
        val startTitleScale = 0.40f
        val startTitleLeft = (startLbl.centerX() - targetTitleW * startTitleScale * 0.22f).coerceAtLeast(dp(16f))
        val startTitleRect = RectF(
            startTitleLeft,
            startLbl.centerY() - targetTitleH * startTitleScale * 0.5f,
            startTitleLeft + targetTitleW * startTitleScale,
            startLbl.centerY() + targetTitleH * startTitleScale * 0.5f
        )
        val heroTitleRect = lerpRect(startTitleRect, targetTitleRect, flightEase)
        val heroTitleAlpha = (flightEase * 2.5f).coerceIn(0f, 1f)

        val spinnerSize = (vh * 0.038f).coerceIn(dp(18f), dp(26f))
        val statusRowTop = targetTitleRect.bottom + dp(12f)
        val spinnerRect = RectF(
            rightColLeft,
            statusRowTop,
            rightColLeft + spinnerSize,
            statusRowTop + spinnerSize
        )
        val spinnerRotZRad = -launchElapsedSec * 5.6f
        val statusTextW = dp(180f).coerceAtMost((vw - spinnerRect.right - marginH).coerceAtLeast(dp(90f)))
        val statusTextRect = RectF(
            spinnerRect.right + dp(10f),
            statusRowTop - dp(3f),
            spinnerRect.right + dp(10f) + statusTextW,
            statusRowTop + spinnerSize + dp(3f)
        )

        return LaunchTransitionState(
            app = launchingApp,
            elapsedSec = launchElapsedSec,
            bgDarken = 0.58f * bgEase,
            bgZoomExtra = 0.14f * bgEase,
            bgBlurProgress = bgEase,
            bgExtraBlurPx = 22f * bgEase,
            clockOffsetX = clockOffsetX,
            clockAlpha = clockAlpha,
            topButtonsOffsetX = topButtonsOffsetX,
            topButtonsAlpha = topButtonsAlpha,
            dockOffsetY = dockOffsetY,
            dockAlpha = dockAlpha,
            heroBannerRect = heroBannerRect,
            heroBannerCornerRadiusPx = heroBannerCornerRadiusPx,
            heroBannerRotYRad = heroBannerRotYRad,
            heroTitleTargetW = targetTitleW.toInt(),
            heroTitleTargetH = targetTitleH.toInt(),
            heroTitleRect = heroTitleRect,
            heroTitleAlpha = heroTitleAlpha,
            statusRowAlpha = statusRowAlpha,
            spinnerRect = spinnerRect,
            spinnerRotZRad = spinnerRotZRad,
            statusTextRect = statusTextRect
        )
    }

    private fun stepEma(current: Float, target: Float, ratePerSec: Float, dtSeconds: Float): Float {
        val alpha = 1f - exp(-ratePerSec * dtSeconds)
        return current + (target - current) * alpha
    }

    private fun lerpRect(a: RectF, b: RectF, t: Float): RectF {
        return RectF(
            a.left + (b.left - a.left) * t,
            a.top + (b.top - a.top) * t,
            a.right + (b.right - a.right) * t,
            a.bottom + (b.bottom - a.bottom) * t
        )
    }

    private fun computeTravelingGlass(
        clockCard: PositionedCard,
        topPositioned: List<Pair<TopButtonSpec, PositionedCard>>,
        appCards: List<Pair<LauncherApp, PositionedCard>>,
        dtSeconds: Float
    ): TravelingGlassState? {
        var targetRect: RectF? = null
        var targetRadius = dp(14f)
        var targetTint = Color(0xFF0E162B)

        if (focusRow == FocusRow.TOP_ROW) {
            if (topFocusIndex == 0) {
                targetRect = padRect(clockCard.scaledRect, dp(2f))
                targetRadius = clockCard.cornerRadiusPx
                targetTint = clockCard.tintColor
            } else {
                val pair = topPositioned.getOrNull(topFocusIndex - 1)
                if (pair != null) {
                    targetRect = padRect(pair.second.scaledRect, dp(2f))
                    targetRadius = pair.second.cornerRadiusPx
                    targetTint = pair.second.tintColor
                }
            }
        } else {
            val pair = appCards.getOrNull(bottomFocusIndex)
            if (pair != null) {
                val (app, card) = pair
                // Pad slightly larger when cushioning a wide manifest banner so the liquid glass rim frames it
                val pad = if (app.hasManifestBanner && app.bannerDrawable != null) dp(5f) else dp(2f)
                targetRect = padRect(card.scaledRect, pad)
                targetRadius = card.cornerRadiusPx + if (app.hasManifestBanner) dp(3f) else 0f
                targetTint = card.tintColor
            }
        }

        val target = targetRect ?: return null
        val targetCenterX = target.centerX() - tugOffsetX * 0.28f
        val targetCenterY = target.centerY() - tugOffsetY * 0.28f
        val targetHalfW = target.width() * 0.5f
        val targetHalfH = target.height() * 0.5f

        if (!glassInitialized) {
            glassInitialized = true
            glassCenterX = targetCenterX
            glassCenterY = targetCenterY
            glassHalfW = targetHalfW
            glassHalfH = targetHalfH
            glassVelX = 0f
            glassVelY = 0f
            glassHalfWVel = 0f
            glassHalfHVel = 0f
            motionDirX = 1f
            motionDirY = 0f
            smoothStrain = 0f
            currentGlassRadius = targetRadius
            currentGlassTint = targetTint
            return TravelingGlassState(
                rect = RectF(target),
                cornerRadiusPx = targetRadius,
                focusBoost = 0.7f,
                tintColor = targetTint,
                motionDirX = 1f,
                motionDirY = 0f,
                stretchAlong = 1f,
                stretchOrtho = 1f
            )
        }

        val clampedDt = dtSeconds.coerceIn(0.001f, 0.05f)
        val subSteps = if (clampedDt > 0.012f) 4 else 3
        val stepDt = clampedDt / subSteps
        val mass = 1.2f
        val stiffness = 405f
        val dampingX = 31.5f
        val dampingY = 42.0f

        for (i in 0 until subSteps) {
            val accX = ((targetCenterX - glassCenterX) * stiffness - glassVelX * dampingX) / mass
            val accY = ((targetCenterY - glassCenterY) * stiffness - glassVelY * dampingY) / mass
            glassVelX += accX * stepDt
            glassVelY += accY * stepDt
            glassCenterX += glassVelX * stepDt
            glassCenterY += glassVelY * stepDt

            val accW = ((targetHalfW - glassHalfW) * stiffness - glassHalfWVel * dampingX) / mass
            val accH = ((targetHalfH - glassHalfH) * stiffness - glassHalfHVel * dampingY) / mass
            glassHalfWVel += accW * stepDt
            glassHalfHVel += accH * stepDt
            glassHalfW = (glassHalfW + glassHalfWVel * stepDt).coerceAtLeast(8f)
            glassHalfH = (glassHalfH + glassHalfHVel * stepDt).coerceAtLeast(8f)
        }

        val travelAlpha = 1f - exp(-26f * clampedDt)
        currentGlassRadius += (targetRadius - currentGlassRadius) * travelAlpha
        currentGlassTint = Color(
            red = currentGlassTint.red + (targetTint.red - currentGlassTint.red) * travelAlpha,
            green = currentGlassTint.green + (targetTint.green - currentGlassTint.green) * travelAlpha,
            blue = currentGlassTint.blue + (targetTint.blue - currentGlassTint.blue) * travelAlpha,
            alpha = 1f
        )

        // Velocity vector deformation + directional motion blur:
        // Convert Android View velocity (Y-down) to GL fragment coords (Y-up)
        val speedPx = hypot(glassVelX, glassVelY)
        val speedDp = speedPx / density.coerceAtLeast(0.5f)
        if (speedDp > 4f) {
            val targetDirX = glassVelX / speedPx
            val targetDirY = -glassVelY / speedPx
            if (smoothStrain < 0.05f) {
                motionDirX = targetDirX
                motionDirY = targetDirY
            } else {
                val dirAlpha = 1f - exp(-30f * clampedDt)
                val blendedX = motionDirX + (targetDirX - motionDirX) * dirAlpha
                val blendedY = motionDirY + (targetDirY - motionDirY) * dirAlpha
                val norm = hypot(blendedX, blendedY).coerceAtLeast(1e-4f)
                motionDirX = blendedX / norm
                motionDirY = blendedY / norm
            }
        }

        val rawStrain = (speedDp / (speedDp + 1020f)).coerceIn(0f, 0.94f)
        val strainAlpha = 1f - exp(-28f * clampedDt)
        smoothStrain += (rawStrain - smoothStrain) * strainAlpha

        val tugDist = hypot(tugOffsetX, tugOffsetY)
        val tugStrain = (tugDist / dp(14f).coerceAtLeast(1f)).coerceIn(0f, 1.35f)
        if (tugDist > dp(0.6f)) {
            val tugDirX = tugOffsetX / tugDist
            val tugDirY = -tugOffsetY / tugDist // GL Y-up
            val tugBlend = (tugStrain * 1.4f).coerceIn(0f, 1f)
            val bx = motionDirX + (tugDirX - motionDirX) * tugBlend
            val by = motionDirY + (tugDirY - motionDirY) * tugBlend
            val bn = hypot(bx, by).coerceAtLeast(1e-4f)
            motionDirX = bx / bn
            motionDirY = by / bn
        }

        val combinedStrain = maxOf(smoothStrain, (tugStrain * 0.95f).coerceAtMost(1.25f))
        val stretchAlong = 1.0f + 0.15f * smoothStrain + 0.18f * tugStrain
        val stretchOrtho = 1.0f / stretchAlong.pow(0.72f)
        val tugVelSpeed = hypot(tugVelX, tugVelY) / density.coerceAtLeast(0.5f)
        val tugBlurPx = ((tugVelSpeed / (tugVelSpeed + 420f)) * 7f * density).coerceIn(0f, 10f)
        val motionBlurPx = maxOf(
            if (smoothStrain > 0.02f) (14f * density * smoothStrain).coerceIn(0f, 24f) else 0f,
            if (tugDist > dp(0.8f)) tugBlurPx else 0f
        )

        val displayCenterX = glassCenterX + tugOffsetX
        val displayCenterY = glassCenterY + tugOffsetY
        val currentRect = RectF(
            displayCenterX - glassHalfW,
            displayCenterY - glassHalfH,
            displayCenterX + glassHalfW,
            displayCenterY + glassHalfH
        )

        return TravelingGlassState(
            rect = currentRect,
            cornerRadiusPx = currentGlassRadius,
            focusBoost = (0.65f + 0.55f * combinedStrain).coerceAtMost(1.25f),
            tintColor = currentGlassTint,
            motionDirX = motionDirX,
            motionDirY = motionDirY,
            stretchAlong = stretchAlong,
            stretchOrtho = stretchOrtho,
            motionBlurPx = motionBlurPx
        )
    }

    private fun stepBoundaryTug(dt: Float) {
        if (isDraggingDock) return
        if (abs(tugOffsetX) < 0.05f && abs(tugOffsetY) < 0.05f &&
            abs(tugVelX) < 0.5f && abs(tugVelY) < 0.5f
        ) {
            tugOffsetX = 0f
            tugOffsetY = 0f
            tugVelX = 0f
            tugVelY = 0f
            return
        }
        val subSteps = if (dt > 0.012f) 3 else 2
        val stepDt = dt / subSteps
        val tugStiffness = 460f
        val tugDamping = 38f
        for (i in 0 until subSteps) {
            val accX = -tugOffsetX * tugStiffness - tugVelX * tugDamping
            val accY = -tugOffsetY * tugStiffness - tugVelY * tugDamping
            tugVelX += accX * stepDt
            tugVelY += accY * stepDt
            tugOffsetX += tugVelX * stepDt
            tugOffsetY += tugVelY * stepDt
        }
    }

    private fun triggerBoundaryTug(dirX: Float, dirY: Float) {
        val kick = dp(320f)
        val maxVel = dp(420f)
        tugVelX = (tugVelX + dirX * kick).coerceIn(-maxVel, maxVel)
        tugVelY = (tugVelY + dirY * kick).coerceIn(-maxVel, maxVel)
    }

    fun handleKeyDown(keyCode: Int, isLongPress: Boolean): Boolean {
        val snap = snapshot
        if (snap.isSettingsOpen) return false
        if (snap.launchingApp != null) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                callbacks.onPlayMoveSfx()
                callbacks.onCancelLaunch()
            }
            return true
        }
        val topSpecs = buildTopSpecs(snap)
        val apps = snap.apps

        return when (keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                callbacks.onPlayEnterSfx()
                callbacks.onToggleEditMode()
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_PAGE_DOWN -> {
                callbacks.onPlayEnterSfx()
                callbacks.onNextWallpaper()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_PAGE_UP -> {
                callbacks.onPlayEnterSfx()
                callbacks.onPreviousWallpaper()
                true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (snap.isEditMode) {
                    callbacks.onPlayEnterSfx()
                    callbacks.onExitEditMode()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (focusRow == FocusRow.TOP_ROW) {
                    if (topFocusIndex > 0) {
                        topFocusIndex--
                        callbacks.onPlayMoveSfx()
                    } else {
                        triggerBoundaryTug(-1f, 0f)
                        if (!isLongPress) callbacks.onPlayMoveSfx()
                    }
                } else if (apps.isNotEmpty()) {
                    val current = apps.getOrNull(bottomFocusIndex)
                    if (snap.isEditMode && current != null) {
                        val canMoveLeft = bottomFocusIndex > 0 && apps[bottomFocusIndex - 1].isPinned == current.isPinned
                        if (canMoveLeft) {
                            callbacks.onPlayMoveSfx()
                            callbacks.onMoveApp(current.packageName, -1)
                        } else {
                            triggerBoundaryTug(-1f, 0f)
                            if (!isLongPress) callbacks.onPlayMoveSfx()
                        }
                    } else if (bottomFocusIndex > 0) {
                        bottomFocusIndex--
                        focusedPackageName = apps[bottomFocusIndex].packageName
                        callbacks.onPlayMoveSfx()
                    } else {
                        triggerBoundaryTug(-1f, 0f)
                        if (!isLongPress) callbacks.onPlayMoveSfx()
                    }
                } else {
                    triggerBoundaryTug(-1f, 0f)
                    if (!isLongPress) callbacks.onPlayMoveSfx()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusRow == FocusRow.TOP_ROW) {
                    if (topFocusIndex < topSpecs.lastIndex) {
                        topFocusIndex++
                        callbacks.onPlayMoveSfx()
                    } else {
                        triggerBoundaryTug(1f, 0f)
                        if (!isLongPress) callbacks.onPlayMoveSfx()
                    }
                } else if (apps.isNotEmpty()) {
                    val current = apps.getOrNull(bottomFocusIndex)
                    if (snap.isEditMode && current != null) {
                        val canMoveRight = bottomFocusIndex < apps.lastIndex && apps[bottomFocusIndex + 1].isPinned == current.isPinned
                        if (canMoveRight) {
                            callbacks.onPlayMoveSfx()
                            callbacks.onMoveApp(current.packageName, 1)
                        } else {
                            triggerBoundaryTug(1f, 0f)
                            if (!isLongPress) callbacks.onPlayMoveSfx()
                        }
                    } else if (bottomFocusIndex < apps.lastIndex) {
                        bottomFocusIndex++
                        focusedPackageName = apps[bottomFocusIndex].packageName
                        callbacks.onPlayMoveSfx()
                    } else {
                        triggerBoundaryTug(1f, 0f)
                        if (!isLongPress) callbacks.onPlayMoveSfx()
                    }
                } else {
                    triggerBoundaryTug(1f, 0f)
                    if (!isLongPress) callbacks.onPlayMoveSfx()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (snap.isEditMode && focusRow == FocusRow.BOTTOM_DOCK) {
                    apps.getOrNull(bottomFocusIndex)?.let {
                        callbacks.onPlayMoveSfx()
                        callbacks.onTogglePinApp(it.packageName)
                    }
                } else if (focusRow == FocusRow.BOTTOM_DOCK) {
                    focusRow = FocusRow.TOP_ROW
                    val layout = lastLayout
                    val currentCenterX = layout?.appCards?.getOrNull(bottomFocusIndex)?.second?.baseRect?.centerX()
                    if (layout != null && currentCenterX != null) {
                        topFocusIndex = if (currentCenterX < layout.clockCard.baseRect.right + dp(40f)) {
                            0
                        } else {
                            topSpecs.lastIndex
                        }
                    }
                    callbacks.onPlayMoveSfx()
                } else {
                    triggerBoundaryTug(0f, -1f)
                    if (!isLongPress) callbacks.onPlayMoveSfx()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (snap.isEditMode && focusRow == FocusRow.BOTTOM_DOCK) {
                    apps.getOrNull(bottomFocusIndex)?.let {
                        callbacks.onPlayMoveSfx()
                        callbacks.onToggleHideApp(it.packageName)
                    }
                } else if (focusRow == FocusRow.TOP_ROW && apps.isNotEmpty()) {
                    focusRow = FocusRow.BOTTOM_DOCK
                    callbacks.onPlayMoveSfx()
                } else {
                    triggerBoundaryTug(0f, 1f)
                    if (!isLongPress) callbacks.onPlayMoveSfx()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (isLongPress && focusRow == FocusRow.BOTTOM_DOCK) {
                    callbacks.onPlayEnterSfx()
                    callbacks.onToggleEditMode()
                    return true
                }
                activateFocused()
                true
            }
            else -> false
        }
    }

    fun handleTouchDown(x: Float, y: Float) {
        if (snapshot.launchingApp != null) return
        touchDownX = x
        touchDownY = y
        lastTouchX = x
        touchMoved = false
        val layout = lastLayout ?: return
        isDraggingDock = layout.appCards.isNotEmpty() && y >= layout.appCards.first().second.baseRect.top - dp(16f)
    }

    fun handleTouchMove(x: Float, y: Float) {
        if (snapshot.launchingApp != null) return
        if (abs(x - touchDownX) > dp(8f) || abs(y - touchDownY) > dp(8f)) {
            touchMoved = true
        }
        if (isDraggingDock && touchMoved) {
            val dx = lastTouchX - x
            val rawTarget = targetDockScrollPx + dx
            val clamped = rawTarget.coerceIn(0f, maxDockScrollPx)
            targetDockScrollPx = clamped
            dockScrollPx = clamped
            val overscroll = rawTarget - clamped
            if (overscroll != 0f) {
                tugOffsetX = (tugOffsetX - overscroll * 0.35f).coerceIn(-dp(22f), dp(22f))
            }
        }
        lastTouchX = x
    }

    fun handleTouchUp(x: Float, y: Float) {
        val wasDrag = touchMoved
        isDraggingDock = false
        if (wasDrag) return

        val layout = lastLayout ?: return
        val snap = snapshot
        if (snap.isSettingsOpen || snap.launchingApp != null) return

        for (badge in layout.editBadges) {
            if (badge.rect.contains(x, y)) {
                val app = snap.apps.getOrNull(bottomFocusIndex) ?: return
                callbacks.onPlayEnterSfx()
                when (badge.actionId) {
                    "move_left" -> callbacks.onMoveApp(app.packageName, -1)
                    "move_right" -> callbacks.onMoveApp(app.packageName, 1)
                    "pin" -> callbacks.onTogglePinApp(app.packageName)
                    "hide" -> callbacks.onToggleHideApp(app.packageName)
                }
                return
            }
        }

        if (layout.clockCard.scaledRect.contains(x, y)) {
            focusRow = FocusRow.TOP_ROW
            topFocusIndex = 0
            callbacks.onPlayEnterSfx()
            callbacks.onToggle24hClock()
            return
        }

        layout.topButtons.forEachIndexed { idx, (spec, card) ->
            if (card.scaledRect.contains(x, y)) {
                focusRow = FocusRow.TOP_ROW
                topFocusIndex = idx + 1
                activateTopButton(spec.id)
                return
            }
        }

        layout.appCards.forEachIndexed { idx, (app, card) ->
            if (card.scaledRect.contains(x, y)) {
                focusRow = FocusRow.BOTTOM_DOCK
                bottomFocusIndex = idx
                focusedPackageName = app.packageName
                if (snap.isEditMode) {
                    callbacks.onPlayEnterSfx()
                    callbacks.onExitEditMode()
                } else {
                    callbacks.onPlayLaunchSfx()
                    callbacks.onLaunchApp(app)
                }
                return
            }
        }
    }

    private fun activateFocused() {
        val snap = snapshot
        val topSpecs = buildTopSpecs(snap)
        if (focusRow == FocusRow.TOP_ROW) {
            val spec = topSpecs.getOrNull(topFocusIndex) ?: return
            activateTopButton(spec.id)
        } else {
            val app = snap.apps.getOrNull(bottomFocusIndex) ?: return
            if (snap.isEditMode) {
                callbacks.onPlayEnterSfx()
                callbacks.onExitEditMode()
            } else {
                callbacks.onPlayLaunchSfx()
                callbacks.onLaunchApp(app)
            }
        }
    }

    private fun activateTopButton(id: String) {
        callbacks.onPlayEnterSfx()
        when (id) {
            "clock" -> callbacks.onToggle24hClock()
            "slideshow" -> callbacks.onToggleSlideshow()
            "next" -> callbacks.onNextWallpaper()
            "organize" -> callbacks.onToggleEditMode()
            "settings" -> callbacks.onOpenSettings()
        }
    }

    private fun buildTopSpecs(snap: DesktopSceneSnapshot): List<TopButtonSpec> {
        val list = mutableListOf(
            TopButtonSpec(
                id = "clock",
                icon = GlIconKind.SETTINGS,
                label = null,
                accentColorInt = 0xFFF8FAFC.toInt(),
                tintColor = Color(0xFF0E162B),
                widthDp = 0f
            )
        )
        if (snap.wallpaperCount > 1) {
            list.add(
                TopButtonSpec(
                    id = "slideshow",
                    icon = if (snap.slideshowEnabled) GlIconKind.PAUSE else GlIconKind.PLAY,
                    label = null,
                    accentColorInt = if (snap.slideshowEnabled) 0xFF5CE1E6.toInt() else 0xCCF8FAFC.toInt(),
                    tintColor = Color(0xFF0E162B),
                    widthDp = 40f
                )
            )
            list.add(
                TopButtonSpec(
                    id = "next",
                    icon = GlIconKind.NEXT,
                    label = null,
                    accentColorInt = 0xFFF8FAFC.toInt(),
                    tintColor = Color(0xFF0E162B),
                    widthDp = 40f
                )
            )
        }
        list.add(
            TopButtonSpec(
                id = "organize",
                icon = if (snap.isEditMode) GlIconKind.CHECK else GlIconKind.EDIT,
                label = if (snap.isEditMode) "完成" else "管理应用",
                accentColorInt = if (snap.isEditMode) 0xFFFBBF24.toInt() else 0xFFF8FAFC.toInt(),
                tintColor = if (snap.isEditMode) Color(0xFF2B200E) else Color(0xFF0E162B),
                widthDp = if (snap.isEditMode) 82f else 98f
            )
        )
        list.add(
            TopButtonSpec(
                id = "settings",
                icon = GlIconKind.SETTINGS,
                label = "设置",
                accentColorInt = 0xFF5CE1E6.toInt(),
                tintColor = Color(0xFF0E162B),
                widthDp = 78f
            )
        )
        return list
    }

    private fun scaleRectCentered(src: RectF, scale: Float): RectF {
        if (scale == 1f) return src
        val cx = src.centerX()
        val cy = src.centerY()
        val hw = src.width() * 0.5f * scale
        val hh = src.height() * 0.5f * scale
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    private fun padRect(src: RectF, pad: Float): RectF {
        return RectF(src.left - pad, src.top - pad, src.right + pad, src.bottom + pad)
    }

    private fun offsetRect(src: RectF, dx: Float, dy: Float): RectF {
        if (dx == 0f && dy == 0f) return src
        return RectF(src.left + dx, src.top + dy, src.right + dx, src.bottom + dy)
    }
}

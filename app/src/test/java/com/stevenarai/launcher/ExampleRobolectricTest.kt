package com.stevenarai.launcher

import android.content.Context
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.stevenarai.launcher.data.model.LauncherApp
import com.stevenarai.launcher.data.model.LauncherSettings
import com.stevenarai.launcher.data.repository.WallpaperRepository
import com.stevenarai.launcher.ui.glass.DesktopActionCallbacks
import com.stevenarai.launcher.ui.glass.DesktopGlScene
import com.stevenarai.launcher.ui.glass.DesktopSceneSnapshot
import com.stevenarai.launcher.ui.glass.GlassRegion
import com.stevenarai.launcher.ui.glass.GlassRegionRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Arai Launcher and applicationId matches requested package`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Arai Launcher", appName)
        assertEquals("com.stevenarai.launcher", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `default launcher glass settings match calibrated optical preset`() {
        val defaults = LauncherSettings()
        assertEquals(4.0f, defaults.glassBlurRadiusPx, 0.001f)
        assertEquals(2.00f, defaults.glassRefractiveIndex, 0.001f)
        assertEquals(0.13f, defaults.glassSphericalStrength, 0.001f)
        assertEquals(0.50f, defaults.glassDispersionIntensity, 0.001f)
        assertEquals(0.32f, defaults.glassBrightnessBias, 0.001f)
        assertEquals(0.82f, defaults.glassNoiseStrength, 0.001f)
        assertEquals(0.30f, defaults.glassEdgeRadialBlur, 0.001f)
        assertEquals(0.25f, defaults.wallpaperBottomScrimAlpha, 0.001f)
    }

    @Test
    fun `wallpaper repository scans and provides seeded fallback wallpapers`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = WallpaperRepository(context)
        val result = repo.scanWallpapers("TestWallpapers", allowSeed = true)
        assertEquals(4, result.items.size)
        assertTrue(result.items.all { it.file.exists() && it.fileSizeBytes > 0L })
    }

    @Test
    fun `glass region registry sorts layers cleanly for shader composition`() {
        val registry = GlassRegionRegistry()
        registry.upsert(
            GlassRegion("modal", layer = 2, left = 0f, top = 0f, right = 100f, bottom = 100f, cornerRadiusPx = 12f, focusBoost = 0f, tintColor = Color.Black)
        )
        registry.upsert(
            GlassRegion("hud", layer = 0, left = 0f, top = 0f, right = 50f, bottom = 50f, cornerRadiusPx = 8f, focusBoost = 1f, tintColor = Color.Black)
        )
        val sorted = registry.snapshotSorted()
        assertEquals(listOf("hud", "modal"), sorted.map { it.id })
    }

    @Test
    fun `gl desktop scene synchronizes layout and velocity squash stretch on dpad move`() {
        var launchedPkg: String? = null
        var moveSfxCount = 0
        var launchSfxCount = 0
        val callbacks = object : DesktopActionCallbacks {
            override fun onLaunchApp(app: LauncherApp) { launchedPkg = app.packageName }
            override fun onToggle24hClock() {}
            override fun onToggleSlideshow() {}
            override fun onNextWallpaper() {}
            override fun onPreviousWallpaper() {}
            override fun onToggleEditMode() {}
            override fun onExitEditMode() {}
            override fun onOpenSettings() {}
            override fun onMoveApp(packageName: String, delta: Int) {}
            override fun onTogglePinApp(packageName: String) {}
            override fun onToggleHideApp(packageName: String) {}
            override fun onPlayMoveSfx() { moveSfxCount++ }
            override fun onPlayLaunchSfx() { launchSfxCount++ }
        }
        val scene = DesktopGlScene(density = 2.0f, callbacks = callbacks)
        scene.snapshot = DesktopSceneSnapshot(
            apps = listOf(
                LauncherApp("com.app.one", "Main", "One", null, null, false),
                LauncherApp("com.app.two", "Main", "Two", null, null, false)
            )
        )
        val layout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        assertEquals(2, layout.appCards.size)
        val initialGlassCenterX = layout.travelingGlass!!.rect.centerX()
        assertTrue(scene.handleKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, false))
        assertEquals(1, moveSfxCount)
        assertEquals(0, launchSfxCount)
        // Step a few frames so spring velocity builds up
        var movedLayout = layout
        repeat(3) {
            movedLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        }
        val glass = movedLayout.travelingGlass!!
        assertTrue(glass.rect.centerX() > initialGlassCenterX)
        assertTrue(glass.stretchAlong > 1.0f)
        assertTrue(glass.stretchOrtho < 1.0f)
        assertTrue(glass.motionDirX > 0.9f)
        assertTrue(glass.motionBlurPx > 0f)
        assertTrue(scene.handleKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, false))
        assertEquals("com.app.two", launchedPkg)
        assertEquals(1, moveSfxCount)
        assertEquals(1, launchSfxCount)
    }

    @Test
    fun `boundary navigation triggers elastic tug displacement and deformation then rebounds`() {
        var moveSfxCount = 0
        val callbacks = object : DesktopActionCallbacks {
            override fun onLaunchApp(app: LauncherApp) {}
            override fun onToggle24hClock() {}
            override fun onToggleSlideshow() {}
            override fun onNextWallpaper() {}
            override fun onPreviousWallpaper() {}
            override fun onToggleEditMode() {}
            override fun onExitEditMode() {}
            override fun onOpenSettings() {}
            override fun onMoveApp(packageName: String, delta: Int) {}
            override fun onTogglePinApp(packageName: String) {}
            override fun onToggleHideApp(packageName: String) {}
            override fun onPlayMoveSfx() { moveSfxCount++ }
        }
        val scene = DesktopGlScene(density = 2.0f, callbacks = callbacks)
        scene.snapshot = DesktopSceneSnapshot(
            apps = listOf(LauncherApp("com.app.one", "Main", "One", null, null, false))
        )
        val restLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        val restCenterX = restLayout.travelingGlass!!.rect.centerX()

        // Hit left boundary at index 0
        assertTrue(scene.handleKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, false))
        assertEquals(1, moveSfxCount)
        var tugLayout = restLayout
        repeat(2) {
            tugLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        }
        val tugGlass = tugLayout.travelingGlass!!
        assertTrue(tugGlass.rect.centerX() < restCenterX - 4f)
        assertTrue(tugGlass.stretchAlong > 1.04f)
        assertTrue(tugGlass.stretchOrtho < 0.98f)

        // Allow tug spring to rebound back to rest
        var settledLayout = tugLayout
        repeat(30) {
            settledLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        }
        assertEquals(restCenterX, settledLayout.travelingGlass!!.rect.centerX(), 1.0f)
    }

    @Test
    fun `polyphonic sound effects player loads raw resources and preserves exact wav sample rates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sfx = com.stevenarai.launcher.audio.LauncherSoundEffects(context)
        sfx.playMove()
        sfx.playMove()
        sfx.playEnter()
        sfx.playLaunch()
        sfx.release()

        val moveBytes = context.resources.openRawResource(R.raw.sfx_move).use { it.readBytes() }
        val enterBytes = context.resources.openRawResource(R.raw.sfx_enter).use { it.readBytes() }
        val launchBytes = context.resources.openRawResource(R.raw.sfx_launch).use { it.readBytes() }
        val moveWav = com.stevenarai.launcher.audio.LauncherSoundEffects.parseWav(moveBytes)!!
        val enterWav = com.stevenarai.launcher.audio.LauncherSoundEffects.parseWav(enterBytes)!!
        val launchWav = com.stevenarai.launcher.audio.LauncherSoundEffects.parseWav(launchBytes)!!
        assertEquals(48_000, moveWav.sampleRate)
        assertEquals(48_000, enterWav.sampleRate)
        assertEquals(48_000, launchWav.sampleRate)
        assertTrue(enterWav.durationMs in 1_000L..1_400L)
        assertTrue(launchWav.durationMs in 1_900L..2_400L)
        assertEquals(5_000L, com.stevenarai.launcher.ui.viewmodel.LauncherViewModel.LAUNCH_TRANSITION_DELAY_MS)

        val trimmedEnter = com.stevenarai.launcher.audio.LauncherSoundEffects.trimLeadingSilence(enterWav.pcmBytes, enterWav.sampleRate)
        assertTrue(trimmedEnter.size in 1 until enterWav.pcmBytes.size)
        val resampled44k = com.stevenarai.launcher.audio.LauncherSoundEffects.resampleStereo16(trimmedEnter, 48_000, 44_100)
        assertEquals(44_100, resampled44k.sampleRate)
        assertEquals(enterWav.durationMs.toDouble(), resampled44k.durationMs.toDouble(), 25.0)
    }

    @Test
    fun `app launch animates top bar dock blur zoom dim 360 deg spin and hero flight with EMA`() {
        var cancelCalled = 0
        var enterSfx = 0
        var launchSfx = 0
        val appOne = LauncherApp("com.app.one", "Main", "One", null, null, false)
        val callbacks = object : DesktopActionCallbacks {
            override fun onLaunchApp(app: LauncherApp) {}
            override fun onToggle24hClock() {}
            override fun onToggleSlideshow() {}
            override fun onNextWallpaper() {}
            override fun onPreviousWallpaper() {}
            override fun onToggleEditMode() {}
            override fun onExitEditMode() {}
            override fun onOpenSettings() {}
            override fun onMoveApp(packageName: String, delta: Int) {}
            override fun onTogglePinApp(packageName: String) {}
            override fun onToggleHideApp(packageName: String) {}
            override fun onPlayEnterSfx() { enterSfx++ }
            override fun onPlayLaunchSfx() { launchSfx++ }
            override fun onCancelLaunch() { cancelCalled++ }
        }
        val scene = DesktopGlScene(density = 2.0f, callbacks = callbacks)
        scene.snapshot = DesktopSceneSnapshot(apps = listOf(appOne))
        scene.stepAndBuildLayout(1280f, 720f, 0.016f)

        // Launching app triggers launch SFX only (not enter SFX)
        assertTrue(scene.handleKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, false))
        assertEquals(1, launchSfx)
        assertEquals(0, enterSfx)

        scene.snapshot = scene.snapshot.copy(launchingApp = appOne)
        val frame0 = scene.stepAndBuildLayout(1280f, 720f, 0.016f).launchTransition!!
        assertEquals(0f, frame0.heroBannerRotYRad, 0.001f)
        assertEquals(0f, frame0.clockOffsetX, 0.001f)

        // EMA advances smoothly each frame from rest toward target
        val frame1 = scene.stepAndBuildLayout(1280f, 720f, 0.016f).launchTransition!!
        assertTrue(frame1.clockOffsetX < 0f)
        assertTrue(frame1.topButtonsOffsetX > 0f)
        assertTrue(frame1.dockOffsetY > 0f)
        assertTrue(frame1.heroBannerRotYRad > 0f && frame1.heroBannerRotYRad < 1.0f)

        var midLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        repeat(26) {
            midLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        }
        val midLaunch = midLayout.launchTransition!!
        assertTrue(midLaunch.clockOffsetX < -50f)
        assertTrue(midLaunch.topButtonsOffsetX > 50f)
        assertTrue(midLaunch.dockOffsetY > 30f)
        assertTrue(midLaunch.bgDarken > 0.3f)
        assertTrue(midLaunch.bgZoomExtra > 0.05f)
        assertTrue(midLaunch.bgExtraBlurPx > 10f)
        assertTrue(midLaunch.heroBannerRotYRad > 1.0f && midLaunch.heroBannerRotYRad < 6.283f)

        var settledLayout = midLayout
        repeat(100) {
            settledLayout = scene.stepAndBuildLayout(1280f, 720f, 0.016f)
        }
        val doneLaunch = settledLayout.launchTransition!!
        assertEquals((2.0 * Math.PI).toFloat(), doneLaunch.heroBannerRotYRad, 0.01f)
        assertTrue(doneLaunch.heroBannerRect.centerX() < 640f)
        assertTrue(doneLaunch.heroTitleRect.left >= 640f)
        assertTrue(doneLaunch.heroTitleRect.height() > 50f)
        assertEquals(1.0f, doneLaunch.statusRowAlpha, 0.01f)
        assertTrue(doneLaunch.spinnerRect.top > doneLaunch.heroTitleRect.bottom)
        assertTrue(doneLaunch.spinnerRotZRad != 0f)

        assertTrue(scene.handleKeyDown(KeyEvent.KEYCODE_BACK, false))
        assertEquals(1, cancelCalled)
    }

    @Test
    fun `startup intro loads lottie audio and scales via logarithmic z acceleration to inf`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val compResult = com.airbnb.lottie.LottieCompositionFactory.fromRawResSync(context, R.raw.intro_lottie)
        val comp = compResult.value
        assertTrue(comp != null)
        assertEquals(1280, comp!!.bounds.width())
        assertEquals(720, comp.bounds.height())
        assertTrue(comp.duration in 3_800f..4_200f)

        val sysReadyBytes = context.resources.openRawResource(R.raw.sfx_system_ready).use { it.readBytes() }
        val sysReadyWav = com.stevenarai.launcher.audio.LauncherSoundEffects.parseWav(sysReadyBytes)!!
        assertEquals(44_100, sysReadyWav.sampleRate)
        assertTrue(sysReadyWav.durationMs in 3_900L..4_200L)

        // Verify logarithmic acceleration curve grows monotonically while concave
        val a0 = com.stevenarai.launcher.ui.intro.IntroZoomMath.logarithmicAcceleration(0f)
        val a1 = com.stevenarai.launcher.ui.intro.IntroZoomMath.logarithmicAcceleration(0.2f)
        val a2 = com.stevenarai.launcher.ui.intro.IntroZoomMath.logarithmicAcceleration(0.4f)
        assertTrue(a1 > a0 && a2 > a1)
        assertTrue((a2 - a1) < (a1 - a0))

        // Verify size = d / (d - z) advances smoothly, transitions maskBlend 0->1, and reaches inf
        var state = com.stevenarai.launcher.ui.intro.IntroZoomState()
        assertEquals(1.0f, state.scale, 0.001f)
        assertEquals(0.0f, state.maskBlend, 0.001f)

        var steps = 0
        while (!state.reachedInf && steps < 180) {
            state = com.stevenarai.launcher.ui.intro.IntroZoomMath.stepZoomState(state, 1f / 60f)
            val expected = com.stevenarai.launcher.ui.intro.IntroZoomMath.FOCAL_DISTANCE_D /
                (com.stevenarai.launcher.ui.intro.IntroZoomMath.FOCAL_DISTANCE_D - state.z).coerceAtLeast(1e-4f)
            if (!state.reachedInf) {
                assertEquals(expected, state.scale, 0.01f)
            }
            steps++
        }
        assertTrue(state.reachedInf)
        assertEquals(1.0f, state.maskBlend, 0.001f)
        assertTrue(state.scale >= com.stevenarai.launcher.ui.intro.IntroZoomMath.INF_SCALE_THRESHOLD)
    }

    @Test
    fun `intro motion blur scatters one random ghost along each shape path`() {
        val mb = com.stevenarai.launcher.ui.intro.IntroMotionBlur
        val minFraction = mb.MIN_GHOST_FRACTION
        assertEquals(minFraction, mb.ghostFraction(0f), 0.001f)
        assertEquals(1f, mb.ghostFraction(1f), 0.001f)
        assertTrue(mb.ghostFraction(0.5f) > minFraction && mb.ghostFraction(0.5f) < 1f)
        // Ghosts never sit on top of the current frame, so moving shapes always scatter.
        repeat(50) { assertTrue(mb.ghostFraction(kotlin.random.Random.nextFloat()) > 0f) }

        assertEquals(mb.PLAYBACK_AMOUNT, mb.amount(1f), 0.001f)
        assertTrue(mb.amount(1.6f) > mb.PLAYBACK_AMOUNT)
        assertEquals(2.0f, mb.ghostScale(2f, 1.5f, 0f), 0.001f)
        assertEquals(4f / 3f, mb.ghostScale(2f, 1.5f, 1f), 0.001f)
        assertTrue(mb.ghostScale(2f, 1.5f, 0.5f) in (4f / 3f)..2f)
        assertEquals(0.1f, mb.ghostProgress(0.1f, 0.25f, 1f / 60f, 0f), 0.0001f)
        assertTrue(mb.ghostProgress(0.1f, 0.25f, 1f / 60f, 1f) < 0.1f)
        // Exposure covers the display frame with headroom and is clamped for slow frames.
        assertEquals(
            1f / 60f * mb.SHUTTER_FRAMES,
            mb.exposureSec(1f / 60f),
            0.0001f
        )
        assertEquals(mb.MAX_EXPOSURE_SEC, mb.exposureSec(0.2f), 0.0001f)
    }

    @Test
    fun `intro zoom step grows during acceleration and stays bounded`() {
        var state = com.stevenarai.launcher.ui.intro.IntroZoomState()
        var sawGrowth = false
        var steps = 0
        while (!state.reachedInf && steps < 180) {
            state = com.stevenarai.launcher.ui.intro.IntroZoomMath.stepZoomState(state, 1f / 60f)
            assertTrue(state.zoomStep in 1f..1.6f)
            if (state.zoomStep > 1.01f) sawGrowth = true
            steps++
        }
        assertTrue(sawGrowth)
        assertTrue(state.reachedInf)
    }
}

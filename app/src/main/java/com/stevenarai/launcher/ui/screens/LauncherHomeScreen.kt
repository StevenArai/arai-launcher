package com.stevenarai.launcher.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil.ImageLoader
import com.stevenarai.launcher.audio.LauncherSoundEffects
import com.stevenarai.launcher.audio.LocalSoundEffectPlayer
import com.stevenarai.launcher.data.model.LauncherApp
import com.stevenarai.launcher.ui.components.LocalGlassRegionRegistry
import com.stevenarai.launcher.ui.components.SettingsOverlay
import com.stevenarai.launcher.ui.glass.DesktopActionCallbacks
import com.stevenarai.launcher.ui.glass.DesktopGlScene
import com.stevenarai.launcher.ui.glass.DesktopSceneSnapshot
import com.stevenarai.launcher.ui.glass.GlassRegionRegistry
import com.stevenarai.launcher.ui.glass.GlassRenderParams
import com.stevenarai.launcher.ui.glass.LiquidGlassBackdropView
import com.stevenarai.launcher.ui.intro.IntroRevealController
import com.stevenarai.launcher.ui.intro.StartupIntroOverlay
import com.stevenarai.launcher.ui.viewmodel.LauncherUiState
import com.stevenarai.launcher.ui.viewmodel.SettingsTab

@Composable
fun LauncherHomeScreen(
    uiState: LauncherUiState,
    imageLoader: ImageLoader,
    onLaunchApp: (LauncherApp) -> Unit,
    onCancelLaunch: () -> Unit,
    onToggleEditMode: () -> Unit,
    onExitEditMode: () -> Unit,
    onMoveApp: (String, Int) -> Unit,
    onTogglePinApp: (String) -> Unit,
    onToggleHideApp: (String) -> Unit,
    onOpenSettings: (SettingsTab) -> Unit,
    onCloseSettings: () -> Unit,
    onSelectSettingsTab: (SettingsTab) -> Unit,
    onToggleSlideshow: () -> Unit,
    onSetSlideshowEnabled: (Boolean) -> Unit,
    onNextWallpaper: () -> Unit,
    onPreviousWallpaper: () -> Unit,
    onSelectWallpaper: (Int) -> Unit,
    onSelectInterval: (Int) -> Unit,
    onFolderNameApply: (String) -> Unit,
    onRescanWallpapers: () -> Unit,
    onPermissionUpdated: () -> Unit,
    onChangeBlurRadiusPx: (Float) -> Unit,
    onChangeSphericalStrength: (Float) -> Unit,
    onChangeRefractiveIndex: (Float) -> Unit,
    onChangeDispersion: (Float) -> Unit,
    onChangeBrightnessBias: (Float) -> Unit,
    onChangeNoiseStrength: (Float) -> Unit,
    onChangeEdgeRadialBlur: (Float) -> Unit,
    onChangeBottomScrimAlpha: (Float) -> Unit,
    onToggle24HourClock: (Boolean) -> Unit,
    onResetApps: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val regionRegistry = remember { GlassRegionRegistry() }
    val soundEffects = remember(context) { LauncherSoundEffects(context) }

    DisposableEffect(soundEffects) {
        onDispose { soundEffects.release() }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { onPermissionUpdated() }
    )

    val requestStoragePermission = remember(context) {
        {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            mediaPermissionLauncher.launch(perm)
        }
    }

    val openAllFilesAccessSettings = remember(context) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
        }
    }

    var isGlDesktopRendered by remember { mutableStateOf(false) }
    var introDestroyed by remember { mutableStateOf(false) }
    val introRevealController = remember { IntroRevealController() }

    LaunchedEffect(introDestroyed) {
        if (introDestroyed && !uiState.hasRootStorageAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            withFrameNanos { }
            delay(250L)
            if (!uiState.hasRootStorageAccess) {
                requestStoragePermission()
            }
        }
    }

    val callbacks = remember(uiState.settings.use24HourClock, soundEffects) {
        object : DesktopActionCallbacks {
            override fun onLaunchApp(app: LauncherApp) = onLaunchApp(app)
            override fun onToggle24hClock() = onToggle24HourClock(!uiState.settings.use24HourClock)
            override fun onToggleSlideshow() = onToggleSlideshow()
            override fun onNextWallpaper() = onNextWallpaper()
            override fun onPreviousWallpaper() = onPreviousWallpaper()
            override fun onToggleEditMode() = onToggleEditMode()
            override fun onExitEditMode() = onExitEditMode()
            override fun onOpenSettings() = onOpenSettings(SettingsTab.WALLPAPER)
            override fun onMoveApp(packageName: String, delta: Int) = onMoveApp(packageName, delta)
            override fun onTogglePinApp(packageName: String) = onTogglePinApp(packageName)
            override fun onToggleHideApp(packageName: String) = onToggleHideApp(packageName)
            override fun onPlayMoveSfx() = soundEffects.playMove()
            override fun onPlayEnterSfx() = soundEffects.playEnter()
            override fun onPlayLaunchSfx() = soundEffects.playLaunch()
            override fun onCancelLaunch() = onCancelLaunch()
        }
    }

    val scene = remember(density, soundEffects) { DesktopGlScene(density, callbacks) }

    val sceneSnapshot = remember(
        uiState.visibleApps,
        uiState.clock,
        uiState.currentWallpaperIndex,
        uiState.wallpapers.size,
        uiState.currentWallpaper?.title,
        uiState.settings.slideshowEnabled,
        uiState.isEditMode,
        uiState.isSettingsOpen,
        uiState.statusBannerMessage,
        uiState.launchingApp
    ) {
        val subtitle = uiState.currentWallpaper?.let {
            "${uiState.currentWallpaperIndex + 1}/${uiState.wallpapers.size} · ${it.title}"
        }.orEmpty()
        DesktopSceneSnapshot(
            apps = uiState.visibleApps,
            clock = uiState.clock,
            wallpaperSubtitle = subtitle,
            slideshowEnabled = uiState.settings.slideshowEnabled,
            wallpaperCount = uiState.wallpapers.size,
            isEditMode = uiState.isEditMode,
            isSettingsOpen = uiState.isSettingsOpen,
            statusMessage = uiState.statusBannerMessage,
            launchingApp = uiState.launchingApp
        )
    }

    val renderParams = remember(
        uiState.settings.glassBlurRadiusPx,
        uiState.settings.glassSphericalStrength,
        uiState.settings.glassRefractiveIndex,
        uiState.settings.glassDispersionIntensity,
        uiState.settings.glassBrightnessBias,
        uiState.settings.glassNoiseStrength,
        uiState.settings.glassEdgeRadialBlur,
        uiState.settings.wallpaperBottomScrimAlpha,
        uiState.isSettingsOpen
    ) {
        GlassRenderParams(
            blurRadiusPx = uiState.settings.glassBlurRadiusPx,
            sphericalStrength = uiState.settings.glassSphericalStrength,
            refractiveIndex = uiState.settings.glassRefractiveIndex,
            dispersionStrength = uiState.settings.glassDispersionIntensity,
            brightnessBias = uiState.settings.glassBrightnessBias,
            noiseStrength = uiState.settings.glassNoiseStrength,
            edgeRadialBlur = uiState.settings.glassEdgeRadialBlur,
            bottomScrimAlpha = uiState.settings.wallpaperBottomScrimAlpha,
            isSettingsOpen = uiState.isSettingsOpen
        )
    }

    CompositionLocalProvider(
        LocalGlassRegionRegistry provides regionRegistry,
        LocalSoundEffectPlayer provides soundEffects
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            // Entire TV Desktop (wallpaper, two-layer box blur, clock, pills, banners, icons, labels, focus springs)
            // rendered synchronously in one frame-locked OpenGL ES 2.0 scene
            LiquidGlassBackdropView(
                regionRegistry = regionRegistry,
                scene = scene,
                sceneSnapshot = sceneSnapshot,
                wallpaperId = uiState.currentWallpaper?.id,
                wallpaperBitmap = uiState.currentWallpaperBitmap,
                renderParams = renderParams,
                isIntroActive = !introDestroyed,
                revealController = introRevealController,
                onDesktopReady = { isGlDesktopRendered = true }
            )

            AnimatedVisibility(
                visible = uiState.isSettingsOpen && introDestroyed,
                enter = fadeIn() + scaleIn(initialScale = 0.96f),
                exit = fadeOut() + scaleOut(targetScale = 0.96f)
            ) {
                SettingsOverlay(
                    uiState = uiState,
                    imageLoader = imageLoader,
                    onClose = onCloseSettings,
                    onSelectTab = onSelectSettingsTab,
                    onFolderNameApply = onFolderNameApply,
                    onRescanWallpapers = onRescanWallpapers,
                    onRequestStoragePermission = requestStoragePermission,
                    onOpenAllFilesAccess = openAllFilesAccessSettings,
                    onSelectWallpaper = onSelectWallpaper,
                    onToggleSlideshow = onSetSlideshowEnabled,
                    onSelectInterval = onSelectInterval,
                    onChangeBlurRadiusPx = onChangeBlurRadiusPx,
                    onChangeSphericalStrength = onChangeSphericalStrength,
                    onChangeRefractiveIndex = onChangeRefractiveIndex,
                    onChangeDispersion = onChangeDispersion,
                    onChangeBrightnessBias = onChangeBrightnessBias,
                    onChangeNoiseStrength = onChangeNoiseStrength,
                    onChangeEdgeRadialBlur = onChangeEdgeRadialBlur,
                    onChangeBottomScrimAlpha = onChangeBottomScrimAlpha,
                    onToggle24HourClock = onToggle24HourClock,
                    onMoveApp = { pkg, delta -> onMoveApp(pkg, delta) },
                    onTogglePinApp = onTogglePinApp,
                    onToggleHideApp = onToggleHideApp,
                    onResetApps = onResetApps
                )
            }

            if (!introDestroyed) {
                StartupIntroOverlay(
                    isDesktopContentReady = uiState.isDesktopDataReady && isGlDesktopRendered,
                    revealController = introRevealController,
                    onIntroDestroyed = { introDestroyed = true }
                )
            }
        }
    }
}

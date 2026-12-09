package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.LauncherHomeScreen
import com.example.ui.theme.PrismTvTheme
import com.example.ui.viewmodel.LauncherViewModel
import com.example.ui.viewmodel.SettingsTab

class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        hideSystemBarsForTv()

        setContent {
            PrismTvTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                LauncherHomeScreen(
                    uiState = uiState,
                    imageLoader = viewModel.imageLoader,
                    onLaunchApp = viewModel::launchApp,
                    onCancelLaunch = viewModel::cancelLaunch,
                    onToggleEditMode = viewModel::toggleEditMode,
                    onExitEditMode = { viewModel.setEditMode(false) },
                    onMoveApp = { pkg, delta -> viewModel.moveApp(pkg, delta, visibleOnly = !uiState.isSettingsOpen) },
                    onTogglePinApp = viewModel::togglePinApp,
                    onToggleHideApp = viewModel::toggleHideApp,
                    onOpenSettings = { tab: SettingsTab -> viewModel.openSettings(tab) },
                    onCloseSettings = viewModel::closeSettings,
                    onSelectSettingsTab = viewModel::selectSettingsTab,
                    onToggleSlideshow = viewModel::toggleSlideshow,
                    onSetSlideshowEnabled = viewModel::setSlideshowEnabled,
                    onNextWallpaper = viewModel::nextWallpaper,
                    onPreviousWallpaper = viewModel::previousWallpaper,
                    onSelectWallpaper = viewModel::selectWallpaper,
                    onSelectInterval = viewModel::setSlideshowInterval,
                    onFolderNameApply = viewModel::setWallpaperFolderName,
                    onRescanWallpapers = { viewModel.scanWallpapers(allowSeed = false) },
                    onPermissionUpdated = viewModel::refreshStoragePermissionStateAndScan,
                    onChangeBlurRadiusPx = viewModel::setGlassBlurRadiusPx,
                    onChangeSphericalStrength = viewModel::setGlassSphericalStrength,
                    onChangeRefractiveIndex = viewModel::setGlassRefractiveIndex,
                    onChangeDispersion = viewModel::setGlassDispersionIntensity,
                    onChangeBrightnessBias = viewModel::setGlassBrightnessBias,
                    onToggle24HourClock = viewModel::setUse24HourClock,
                    onResetApps = viewModel::resetAppCustomization
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBarsForTv()
        viewModel.clearLaunchOverlayOnResume()
        viewModel.refreshInstalledApps()
        viewModel.refreshStoragePermissionStateAndScan()
    }

    private fun hideSystemBarsForTv() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

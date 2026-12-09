package com.stevenarai.launcher.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.stevenarai.launcher.data.model.LauncherApp
import com.stevenarai.launcher.data.model.LauncherSettings
import com.stevenarai.launcher.data.model.WallpaperItem
import com.stevenarai.launcher.data.preferences.LauncherPreferencesRepository
import com.stevenarai.launcher.data.repository.InstalledAppsRepository
import com.stevenarai.launcher.data.repository.WallpaperPreloader
import com.stevenarai.launcher.data.repository.WallpaperRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SettingsTab {
    WALLPAPER,
    LIQUID_GLASS,
    APPS
}

data class ClockDisplay(
    val timeText: String = "09:30",
    val periodText: String = "",
    val dateText: String = ""
)

data class LauncherUiState(
    val settings: LauncherSettings = LauncherSettings(),
    val visibleApps: List<LauncherApp> = emptyList(),
    val allApps: List<LauncherApp> = emptyList(),
    val wallpapers: List<WallpaperItem> = emptyList(),
    val currentWallpaperIndex: Int = 0,
    val currentWallpaperBitmap: Bitmap? = null,
    val wallpaperFolderPath: String = "",
    val hasRootStorageAccess: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val clock: ClockDisplay = ClockDisplay(),
    val isEditMode: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val activeSettingsTab: SettingsTab = SettingsTab.WALLPAPER,
    val isScanningWallpapers: Boolean = false,
    val preloadedCount: Int = 0,
    val statusBannerMessage: String? = null,
    val launchingApp: LauncherApp? = null,
    val isDesktopDataReady: Boolean = false
) {
    val currentWallpaper: WallpaperItem?
        get() = wallpapers.getOrNull(currentWallpaperIndex)
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val preferencesRepository = LauncherPreferencesRepository(application)
    private val installedAppsRepository = InstalledAppsRepository(application)
    private val wallpaperRepository = WallpaperRepository(application)
    private val wallpaperPreloader = WallpaperPreloader(application)

    val imageLoader: ImageLoader
        get() = wallpaperPreloader.imageLoader

    private val rawAppsFlow = MutableStateFlow<List<LauncherApp>>(emptyList())
    private val wallpapersFlow = MutableStateFlow<List<WallpaperItem>>(emptyList())
    private val currentWallpaperIndexFlow = MutableStateFlow(0)
    private val currentWallpaperBitmapFlow = MutableStateFlow<Bitmap?>(null)
    private val wallpaperFolderPathFlow = MutableStateFlow("")
    private val hasRootStorageAccessFlow = MutableStateFlow(wallpaperRepository.hasMediaReadPermission())
    private val hasAllFilesAccessFlow = MutableStateFlow(wallpaperRepository.hasAllFilesAccess())
    private val clockFlow = MutableStateFlow(ClockDisplay())
    private val isEditModeFlow = MutableStateFlow(false)
    private val isSettingsOpenFlow = MutableStateFlow(false)
    private val activeSettingsTabFlow = MutableStateFlow(SettingsTab.WALLPAPER)
    private val isScanningFlow = MutableStateFlow(false)
    private val preloadedCountFlow = MutableStateFlow(0)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val launchingAppFlow = MutableStateFlow<LauncherApp?>(null)
    private val appsLoadedFlow = MutableStateFlow(false)
    private val wallpaperLoadedFlow = MutableStateFlow(false)

    private var slideshowJob: Job? = null
    private var pendingLaunchJob: Job? = null
    private var lastScannedFolder: String? = null
    internal var launchDelayMs: Long = LAUNCH_TRANSITION_DELAY_MS

    private val wallpaperMetaFlow = combine(
        wallpapersFlow,
        currentWallpaperIndexFlow,
        currentWallpaperBitmapFlow,
        wallpaperFolderPathFlow
    ) { wallpapers, idx, bmp, path ->
        WallpaperMeta(wallpapers, idx, bmp, path)
    }

    private val storageAndClockFlow = combine(
        hasRootStorageAccessFlow,
        hasAllFilesAccessFlow,
        clockFlow
    ) { rootAccess, allFiles, clock ->
        Triple(rootAccess, allFiles, clock)
    }

    private val uiFlagsFlow = combine(
        combine(isEditModeFlow, isSettingsOpenFlow, activeSettingsTabFlow) { edit, settings, tab ->
            Triple(edit, settings, tab)
        },
        combine(isScanningFlow, preloadedCountFlow, statusMessageFlow, launchingAppFlow) { scanning, preloaded, msg, launching ->
            Quad(scanning, preloaded, msg, launching)
        },
        combine(appsLoadedFlow, wallpaperLoadedFlow) { appsReady, wallReady ->
            appsReady && wallReady
        }
    ) { left, right, desktopReady ->
        InternalUiFlags(
            isEditMode = left.first,
            isSettingsOpen = left.second,
            activeTab = left.third,
            isScanning = right.first,
            preloadedCount = right.second,
            statusMessage = right.third,
            launchingApp = right.fourth,
            isDesktopDataReady = desktopReady
        )
    }

    val uiState: StateFlow<LauncherUiState> = combine(
        preferencesRepository.settingsFlow,
        rawAppsFlow,
        wallpaperMetaFlow,
        storageAndClockFlow,
        uiFlagsFlow
    ) { settings, rawApps, wMeta, storageClock, flags ->
        val mergedApps = mergeAppsWithSettings(rawApps, settings)
        val visibleApps = mergedApps.filterNot { it.isHidden }
        val safeIdx = if (wMeta.wallpapers.isEmpty()) 0 else wMeta.index.coerceIn(0, wMeta.wallpapers.lastIndex)
        LauncherUiState(
            settings = settings,
            visibleApps = visibleApps,
            allApps = mergedApps,
            wallpapers = wMeta.wallpapers,
            currentWallpaperIndex = safeIdx,
            currentWallpaperBitmap = wMeta.currentBitmap,
            wallpaperFolderPath = wMeta.folderPath,
            hasRootStorageAccess = storageClock.first,
            hasAllFilesAccess = storageClock.second,
            clock = storageClock.third,
            isEditMode = flags.isEditMode,
            isSettingsOpen = flags.isSettingsOpen,
            activeSettingsTab = flags.activeTab,
            isScanningWallpapers = flags.isScanning,
            preloadedCount = flags.preloadedCount,
            statusBannerMessage = flags.statusMessage,
            launchingApp = flags.launchingApp,
            isDesktopDataReady = flags.isDesktopDataReady
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LauncherUiState()
    )

    init {
        viewModelScope.launch {
            preferencesRepository.migrateGlassDefaultsIfNeeded()
        }
        refreshInstalledApps()
        startClockTicker()
        observeSettingsForWallpapersAndSlideshow()
    }

    private fun observeSettingsForWallpapersAndSlideshow() {
        viewModelScope.launch {
            preferencesRepository.settingsFlow
                .map { it.wallpaperFolderName }
                .distinctUntilChanged()
                .collect { folder ->
                    if (lastScannedFolder != folder) {
                        lastScannedFolder = folder
                        scanWallpapers(folderName = folder, allowSeed = true)
                    }
                }
        }

        viewModelScope.launch {
            preferencesRepository.settingsFlow
                .map { it.slideshowEnabled to it.slideshowIntervalSeconds }
                .distinctUntilChanged()
                .collect { (enabled, intervalSec) ->
                    restartSlideshow(enabled, intervalSec)
                }
        }

        viewModelScope.launch {
            preferencesRepository.settingsFlow
                .map { it.use24HourClock }
                .distinctUntilChanged()
                .collect { use24h ->
                    updateClockNow(use24h)
                }
        }
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (isActive) {
                updateClockNow(uiState.value.settings.use24HourClock)
                delay(1_000L)
            }
        }
    }

    private fun updateClockNow(use24h: Boolean) {
        val now = Date()
        val timePattern = if (use24h) "HH:mm" else "hh:mm"
        val timeFormat = SimpleDateFormat(timePattern, Locale.getDefault())
        val periodFormat = SimpleDateFormat("a", Locale.getDefault())
        val dateFormat = SimpleDateFormat("M月d日 EEEE", Locale.CHINESE)

        clockFlow.value = ClockDisplay(
            timeText = timeFormat.format(now),
            periodText = if (use24h) "" else periodFormat.format(now),
            dateText = dateFormat.format(now)
        )
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            rawAppsFlow.value = installedAppsRepository.loadInstalledApps()
            appsLoadedFlow.value = true
        }
    }

    fun refreshStoragePermissionStateAndScan() {
        hasRootStorageAccessFlow.value = wallpaperRepository.hasMediaReadPermission()
        hasAllFilesAccessFlow.value = wallpaperRepository.hasAllFilesAccess()
        scanWallpapers(allowSeed = true)
    }

    fun scanWallpapers(
        folderName: String = uiState.value.settings.wallpaperFolderName,
        allowSeed: Boolean = false
    ) {
        viewModelScope.launch {
            isScanningFlow.value = true
            val result = wallpaperRepository.scanWallpapers(folderName, allowSeed)
            wallpaperFolderPathFlow.value = result.scannedPath
            hasRootStorageAccessFlow.value = result.hasRootStorageAccess
            hasAllFilesAccessFlow.value = result.hasAllFilesAccess
            wallpapersFlow.value = result.items

            val nextIdx = if (result.items.isEmpty()) 0 else currentWallpaperIndexFlow.value.coerceIn(0, result.items.lastIndex)
            currentWallpaperIndexFlow.value = nextIdx

            if (result.items.isNotEmpty()) {
                activateAndPreloadIndex(result.items, nextIdx)
            } else {
                currentWallpaperBitmapFlow.value = null
                preloadedCountFlow.value = 0
                wallpaperLoadedFlow.value = true
            }
            isScanningFlow.value = false
        }
    }

    fun nextWallpaper() {
        val list = wallpapersFlow.value
        if (list.size <= 1) return
        selectWallpaper((currentWallpaperIndexFlow.value + 1) % list.size)
    }

    fun previousWallpaper() {
        val list = wallpapersFlow.value
        if (list.size <= 1) return
        selectWallpaper((currentWallpaperIndexFlow.value - 1 + list.size) % list.size)
    }

    fun selectWallpaper(index: Int) {
        val list = wallpapersFlow.value
        if (list.isEmpty()) return
        val safe = index.coerceIn(0, list.lastIndex)
        currentWallpaperIndexFlow.value = safe
        activateAndPreloadIndex(list, safe)
    }

    private fun activateAndPreloadIndex(items: List<WallpaperItem>, index: Int) {
        val currentItem = items.getOrNull(index) ?: return
        wallpaperPreloader.preloadThumbnails(items, index)
        viewModelScope.launch {
            try {
                val bmp = wallpaperPreloader.getOrDecodeWallpaperBitmap(currentItem)
                if (bmp != null) {
                    currentWallpaperBitmapFlow.value = bmp
                }
                preloadedCountFlow.value = wallpaperPreloader.preloadUpcomingBitmaps(items, index)
            } finally {
                wallpaperLoadedFlow.value = true
            }
        }
    }

    private fun restartSlideshow(enabled: Boolean, intervalSeconds: Int) {
        slideshowJob?.cancel()
        if (!enabled) return
        slideshowJob = viewModelScope.launch {
            while (isActive) {
                delay(intervalSeconds * 1_000L)
                if (!isSettingsOpenFlow.value && wallpapersFlow.value.size > 1) {
                    nextWallpaper()
                }
            }
        }
    }

    fun launchApp(app: LauncherApp) {
        if (launchingAppFlow.value != null) return
        launchingAppFlow.value = app
        pendingLaunchJob?.cancel()
        pendingLaunchJob = viewModelScope.launch {
            delay(launchDelayMs)
            val launched = installedAppsRepository.launchApp(app)
            if (!launched) {
                launchingAppFlow.value = null
                showTemporaryMessage("无法启动 ${app.label}")
            } else {
                delay(650L)
                if (launchingAppFlow.value?.packageName == app.packageName) {
                    launchingAppFlow.value = null
                }
            }
        }
    }

    fun cancelLaunch() {
        if (launchingAppFlow.value == null) return
        pendingLaunchJob?.cancel()
        pendingLaunchJob = null
        launchingAppFlow.value = null
    }

    fun clearLaunchOverlayOnResume() {
        cancelLaunch()
    }

    fun toggleEditMode() {
        isEditModeFlow.value = !isEditModeFlow.value
    }

    fun setEditMode(enabled: Boolean) {
        isEditModeFlow.value = enabled
    }

    fun openSettings(tab: SettingsTab = SettingsTab.WALLPAPER) {
        activeSettingsTabFlow.value = tab
        isSettingsOpenFlow.value = true
    }

    fun closeSettings() {
        isSettingsOpenFlow.value = false
    }

    fun selectSettingsTab(tab: SettingsTab) {
        activeSettingsTabFlow.value = tab
    }

    fun toggleSlideshow() {
        viewModelScope.launch {
            preferencesRepository.setSlideshowEnabled(!uiState.value.settings.slideshowEnabled)
        }
    }

    fun setSlideshowEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSlideshowEnabled(enabled)
        }
    }

    fun setSlideshowInterval(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setSlideshowInterval(seconds)
        }
    }

    fun setWallpaperFolderName(folderName: String) {
        viewModelScope.launch {
            preferencesRepository.setWallpaperFolderName(folderName)
        }
    }

    fun setGlassBlurRadiusPx(radiusPx: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassBlurRadiusPx(radiusPx)
        }
    }

    fun setGlassSphericalStrength(strength: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassSphericalStrength(strength)
        }
    }

    fun setGlassRefractiveIndex(ior: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassRefractiveIndex(ior)
        }
    }

    fun setGlassDispersionIntensity(dispersion: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassDispersionIntensity(dispersion)
        }
    }

    fun setGlassBrightnessBias(bias: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassBrightnessBias(bias)
        }
    }

    fun setGlassNoiseStrength(strength: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassNoiseStrength(strength)
        }
    }

    fun setGlassEdgeRadialBlur(strength: Float) {
        viewModelScope.launch {
            preferencesRepository.setGlassEdgeRadialBlur(strength)
        }
    }

    fun setWallpaperBottomScrimAlpha(alpha: Float) {
        viewModelScope.launch {
            preferencesRepository.setWallpaperBottomScrimAlpha(alpha)
        }
    }

    fun setUse24HourClock(use24h: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUse24HourClock(use24h)
        }
    }

    fun togglePinApp(packageName: String) {
        viewModelScope.launch {
            preferencesRepository.togglePinPackage(packageName)
        }
    }

    fun toggleHideApp(packageName: String) {
        viewModelScope.launch {
            preferencesRepository.toggleHidePackage(packageName)
        }
    }

    fun moveApp(packageName: String, delta: Int, visibleOnly: Boolean = true) {
        viewModelScope.launch {
            val currentList = if (visibleOnly) uiState.value.visibleApps else uiState.value.allApps
            val targetIdx = currentList.indexOfFirst { it.packageName == packageName }
            if (targetIdx == -1) return@launch
            val swapIdx = targetIdx + delta
            if (swapIdx !in currentList.indices) return@launch

            val targetApp = currentList[targetIdx]
            val neighborApp = currentList[swapIdx]
            if (targetApp.isPinned != neighborApp.isPinned) {
                showTemporaryMessage("置顶应用固定在前列")
                return@launch
            }

            val fullOrder = uiState.value.allApps.map { it.packageName }.toMutableList()
            val fullIdxA = fullOrder.indexOf(targetApp.packageName)
            val fullIdxB = fullOrder.indexOf(neighborApp.packageName)
            if (fullIdxA != -1 && fullIdxB != -1) {
                fullOrder[fullIdxA] = neighborApp.packageName
                fullOrder[fullIdxB] = targetApp.packageName
                preferencesRepository.saveCustomOrder(fullOrder)
            }
        }
    }

    fun resetAppCustomization() {
        viewModelScope.launch {
            preferencesRepository.resetAppCustomization()
            showTemporaryMessage("已恢复默认应用排序与显示")
        }
    }

    private fun showTemporaryMessage(msg: String) {
        statusMessageFlow.value = msg
        viewModelScope.launch {
            delay(2_200L)
            if (statusMessageFlow.value == msg) {
                statusMessageFlow.value = null
            }
        }
    }

    private fun mergeAppsWithSettings(
        rawApps: List<LauncherApp>,
        settings: LauncherSettings
    ): List<LauncherApp> {
        val customOrderIndex = settings.customOrder.withIndex().associate { it.value to it.index }
        return rawApps.map { app ->
            app.copy(
                isPinned = app.packageName in settings.pinnedPackages,
                isHidden = app.packageName in settings.hiddenPackages
            )
        }.sortedWith(
            compareBy<LauncherApp>(
                { !it.isPinned },
                { customOrderIndex[it.packageName] ?: Int.MAX_VALUE },
                { it.label.lowercase() }
            )
        )
    }

    private data class WallpaperMeta(
        val wallpapers: List<WallpaperItem>,
        val index: Int,
        val currentBitmap: Bitmap?,
        val folderPath: String
    )

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private data class InternalUiFlags(
        val isEditMode: Boolean,
        val isSettingsOpen: Boolean,
        val activeTab: SettingsTab,
        val isScanning: Boolean,
        val preloadedCount: Int,
        val statusMessage: String?,
        val launchingApp: LauncherApp?,
        val isDesktopDataReady: Boolean
    )

    companion object {
        const val LAUNCH_TRANSITION_DELAY_MS = 5_000L
    }
}

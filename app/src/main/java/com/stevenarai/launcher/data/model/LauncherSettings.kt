package com.stevenarai.launcher.data.model

data class LauncherSettings(
    val wallpaperFolderName: String = DEFAULT_WALLPAPER_FOLDER,
    val slideshowEnabled: Boolean = true,
    val slideshowIntervalSeconds: Int = 15,
    val glassBlurRadiusPx: Float = 4.0f,
    val glassSphericalStrength: Float = 0.13f,
    val glassRefractiveIndex: Float = 2.00f,
    val glassDispersionIntensity: Float = 0.50f,
    val glassBrightnessBias: Float = 0.32f,
    val glassNoiseStrength: Float = 0.82f,
    val glassEdgeRadialBlur: Float = 0.30f,
    val wallpaperBottomScrimAlpha: Float = 0.25f,
    val use24HourClock: Boolean = true,
    val pinnedPackages: Set<String> = emptySet(),
    val hiddenPackages: Set<String> = emptySet(),
    val customOrder: List<String> = emptyList()
) {
    companion object {
        const val DEFAULT_WALLPAPER_FOLDER = "Wallpapers"
    }
}

package com.stevenarai.launcher.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stevenarai.launcher.data.model.LauncherSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.launcherDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "arai_launcher_prefs"
)

class LauncherPreferencesRepository(private val context: Context) {

    private object Keys {
        val WALLPAPER_FOLDER = stringPreferencesKey("wallpaper_folder_name")
        val SLIDESHOW_ENABLED = booleanPreferencesKey("slideshow_enabled")
        val SLIDESHOW_INTERVAL = intPreferencesKey("slideshow_interval_seconds")
        val GLASS_PARAMS_VERSION = intPreferencesKey("glass_params_version")
        val GLASS_BLUR_RADIUS = floatPreferencesKey("glass_blur_radius_px")
        val GLASS_SPHERICAL = floatPreferencesKey("glass_spherical_strength")
        val GLASS_IOR = floatPreferencesKey("glass_refractive_index")
        val GLASS_DISPERSION = floatPreferencesKey("glass_dispersion_intensity")
        val GLASS_BRIGHTNESS = floatPreferencesKey("glass_brightness_bias")
        val GLASS_NOISE = floatPreferencesKey("glass_noise_strength")
        val GLASS_RADIAL_BLUR = floatPreferencesKey("glass_edge_radial_blur")
        val WALLPAPER_BOTTOM_SCRIM = floatPreferencesKey("wallpaper_bottom_scrim_alpha")
        val USE_24H_CLOCK = booleanPreferencesKey("use_24_hour_clock")
        val PINNED_PACKAGES = stringSetPreferencesKey("pinned_packages")
        val HIDDEN_PACKAGES = stringSetPreferencesKey("hidden_packages")
        val CUSTOM_ORDER = stringPreferencesKey("custom_order_csv")
    }

    val settingsFlow: Flow<LauncherSettings> = context.launcherDataStore.data.map { prefs ->
        val orderCsv = prefs[Keys.CUSTOM_ORDER].orEmpty()
        val parsedOrder = if (orderCsv.isBlank()) {
            emptyList()
        } else {
            orderCsv.split("|").filter { it.isNotBlank() }
        }
        val isV2 = prefs[Keys.GLASS_PARAMS_VERSION] == GLASS_PARAMS_VERSION_CURRENT
        LauncherSettings(
            wallpaperFolderName = prefs[Keys.WALLPAPER_FOLDER]
                ?.takeIf { it.isNotBlank() }
                ?: LauncherSettings.DEFAULT_WALLPAPER_FOLDER,
            slideshowEnabled = prefs[Keys.SLIDESHOW_ENABLED] ?: true,
            slideshowIntervalSeconds = prefs[Keys.SLIDESHOW_INTERVAL] ?: 15,
            glassBlurRadiusPx = ((if (isV2) prefs[Keys.GLASS_BLUR_RADIUS] else null) ?: 4.0f).coerceIn(0f, 32f),
            glassSphericalStrength = ((if (isV2) prefs[Keys.GLASS_SPHERICAL] else null) ?: 0.13f).coerceIn(0f, 1f),
            glassRefractiveIndex = ((if (isV2) prefs[Keys.GLASS_IOR] else null) ?: 2.00f).coerceIn(1.00f, 2.00f),
            glassDispersionIntensity = ((if (isV2) prefs[Keys.GLASS_DISPERSION] else null) ?: 0.50f).coerceIn(0f, 1f),
            glassBrightnessBias = ((if (isV2) prefs[Keys.GLASS_BRIGHTNESS] else null) ?: 0.32f).coerceIn(-0.50f, 0.50f),
            glassNoiseStrength = ((if (isV2) prefs[Keys.GLASS_NOISE] else null) ?: 0.82f).coerceIn(0f, 1f),
            glassEdgeRadialBlur = ((if (isV2) prefs[Keys.GLASS_RADIAL_BLUR] else null) ?: 0.30f).coerceIn(0f, 1f),
            wallpaperBottomScrimAlpha = (prefs[Keys.WALLPAPER_BOTTOM_SCRIM] ?: 0.25f).coerceIn(0f, 1f),
            use24HourClock = prefs[Keys.USE_24H_CLOCK] ?: true,
            pinnedPackages = prefs[Keys.PINNED_PACKAGES] ?: emptySet(),
            hiddenPackages = prefs[Keys.HIDDEN_PACKAGES] ?: emptySet(),
            customOrder = parsedOrder
        )
    }

    suspend fun migrateGlassDefaultsIfNeeded() {
        context.launcherDataStore.edit { prefs ->
            if (prefs[Keys.GLASS_PARAMS_VERSION] != GLASS_PARAMS_VERSION_CURRENT) {
                prefs[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
                prefs[Keys.GLASS_BLUR_RADIUS] = 4.0f
                prefs[Keys.GLASS_SPHERICAL] = 0.13f
                prefs[Keys.GLASS_IOR] = 2.00f
                prefs[Keys.GLASS_DISPERSION] = 0.50f
                prefs[Keys.GLASS_BRIGHTNESS] = 0.32f
                prefs[Keys.GLASS_NOISE] = 0.82f
                prefs[Keys.GLASS_RADIAL_BLUR] = 0.30f
            }
        }
    }

    suspend fun setWallpaperFolderName(folderName: String) {
        val sanitized = folderName.trim().replace(Regex("[^a-zA-Z0-9_\\-./]"), "")
            .trim('/')
            .ifBlank { LauncherSettings.DEFAULT_WALLPAPER_FOLDER }
        context.launcherDataStore.edit { it[Keys.WALLPAPER_FOLDER] = sanitized }
    }

    suspend fun setSlideshowEnabled(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.SLIDESHOW_ENABLED] = enabled }
    }

    suspend fun setSlideshowInterval(seconds: Int) {
        context.launcherDataStore.edit { it[Keys.SLIDESHOW_INTERVAL] = seconds.coerceIn(5, 300) }
    }

    suspend fun setGlassBlurRadiusPx(radiusPx: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_BLUR_RADIUS] = radiusPx.coerceIn(0f, 32f)
        }
    }

    suspend fun setGlassSphericalStrength(strength: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_SPHERICAL] = strength.coerceIn(0f, 1f)
        }
    }

    suspend fun setGlassRefractiveIndex(ior: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_IOR] = ior.coerceIn(1.00f, 2.00f)
        }
    }

    suspend fun setGlassDispersionIntensity(dispersion: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_DISPERSION] = dispersion.coerceIn(0f, 1f)
        }
    }

    suspend fun setGlassBrightnessBias(bias: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_BRIGHTNESS] = bias.coerceIn(-0.50f, 0.50f)
        }
    }

    suspend fun setGlassNoiseStrength(strength: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_NOISE] = strength.coerceIn(0f, 1f)
        }
    }

    suspend fun setGlassEdgeRadialBlur(strength: Float) {
        context.launcherDataStore.edit {
            it[Keys.GLASS_PARAMS_VERSION] = GLASS_PARAMS_VERSION_CURRENT
            it[Keys.GLASS_RADIAL_BLUR] = strength.coerceIn(0f, 1f)
        }
    }

    suspend fun setWallpaperBottomScrimAlpha(alpha: Float) {
        context.launcherDataStore.edit {
            it[Keys.WALLPAPER_BOTTOM_SCRIM] = alpha.coerceIn(0f, 1f)
        }
    }

    suspend fun setUse24HourClock(use24h: Boolean) {
        context.launcherDataStore.edit { it[Keys.USE_24H_CLOCK] = use24h }
    }

    suspend fun togglePinPackage(packageName: String) {
        context.launcherDataStore.edit { prefs ->
            val current = prefs[Keys.PINNED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.PINNED_PACKAGES] = current
        }
    }

    suspend fun toggleHidePackage(packageName: String) {
        context.launcherDataStore.edit { prefs ->
            val current = prefs[Keys.HIDDEN_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.HIDDEN_PACKAGES] = current
        }
    }

    suspend fun saveCustomOrder(packageOrder: List<String>) {
        context.launcherDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_ORDER] = packageOrder.distinct().joinToString("|")
        }
    }

    suspend fun resetAppCustomization() {
        context.launcherDataStore.edit { prefs ->
            prefs.remove(Keys.PINNED_PACKAGES)
            prefs.remove(Keys.HIDDEN_PACKAGES)
            prefs.remove(Keys.CUSTOM_ORDER)
        }
    }

    companion object {
        private const val GLASS_PARAMS_VERSION_CURRENT = 5
    }
}

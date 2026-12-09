package com.stevenarai.launcher.ui.components

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.stevenarai.launcher.R
import com.stevenarai.launcher.audio.LocalSoundEffectPlayer
import com.stevenarai.launcher.data.model.LauncherApp
import com.stevenarai.launcher.ui.theme.MutedGlassText
import com.stevenarai.launcher.ui.theme.ObsidianNight
import com.stevenarai.launcher.ui.theme.PrismAmber
import com.stevenarai.launcher.ui.theme.PrismCyan
import com.stevenarai.launcher.ui.theme.PrismRose
import com.stevenarai.launcher.ui.theme.PrismViolet
import com.stevenarai.launcher.ui.theme.PureWhite
import com.stevenarai.launcher.ui.theme.SoftWhite
import com.stevenarai.launcher.ui.viewmodel.LauncherUiState
import com.stevenarai.launcher.ui.viewmodel.SettingsTab
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsOverlay(
    uiState: LauncherUiState,
    imageLoader: ImageLoader,
    onClose: () -> Unit,
    onSelectTab: (SettingsTab) -> Unit,
    onFolderNameApply: (String) -> Unit,
    onRescanWallpapers: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onSelectWallpaper: (Int) -> Unit,
    onToggleSlideshow: (Boolean) -> Unit,
    onSelectInterval: (Int) -> Unit,
    onChangeBlurRadiusPx: (Float) -> Unit,
    onChangeSphericalStrength: (Float) -> Unit,
    onChangeRefractiveIndex: (Float) -> Unit,
    onChangeDispersion: (Float) -> Unit,
    onChangeBrightnessBias: (Float) -> Unit,
    onChangeNoiseStrength: (Float) -> Unit,
    onChangeEdgeRadialBlur: (Float) -> Unit,
    onChangeBottomScrimAlpha: (Float) -> Unit,
    onToggle24HourClock: (Boolean) -> Unit,
    onMoveApp: (String, Int) -> Unit,
    onTogglePinApp: (String) -> Unit,
    onToggleHideApp: (String) -> Unit,
    onResetApps: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val initialTabFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { initialTabFocus.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            )
            .padding(horizontal = 28.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 820.dp)
                .fillMaxHeight(0.90f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            cornerRadius = 24.dp,
            opacityOverride = 0.46f,
            glassLayer = 2,
            orderIndex = 0,
            regionKey = "settings_modal_panel",
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopStart
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite
                    )
                    LiquidGlassSurface(
                        modifier = Modifier
                            .size(width = 112.dp, height = 40.dp)
                            .testTag("close_settings_button"),
                        cornerRadius = 50.dp,
                        focusScale = 1.05f,
                        glassLayer = 3,
                        regionKey = "settings_close_btn",
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        onClick = onClose
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.close_settings),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.close_settings),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsTabChip(
                        label = stringResource(R.string.tab_wallpaper),
                        icon = Icons.Rounded.Wallpaper,
                        selected = uiState.activeSettingsTab == SettingsTab.WALLPAPER,
                        onClick = { onSelectTab(SettingsTab.WALLPAPER) },
                        regionKey = "tab_wallpaper",
                        modifier = Modifier
                            .focusRequester(initialTabFocus)
                            .testTag("tab_wallpaper")
                    )
                    SettingsTabChip(
                        label = stringResource(R.string.tab_glass),
                        icon = Icons.Rounded.AutoAwesome,
                        selected = uiState.activeSettingsTab == SettingsTab.LIQUID_GLASS,
                        onClick = { onSelectTab(SettingsTab.LIQUID_GLASS) },
                        regionKey = "tab_glass",
                        modifier = Modifier.testTag("tab_glass")
                    )
                    SettingsTabChip(
                        label = stringResource(R.string.tab_apps),
                        icon = Icons.Rounded.Apps,
                        selected = uiState.activeSettingsTab == SettingsTab.APPS,
                        onClick = { onSelectTab(SettingsTab.APPS) },
                        regionKey = "tab_apps",
                        modifier = Modifier.testTag("tab_apps")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (uiState.activeSettingsTab) {
                        SettingsTab.WALLPAPER -> WallpaperSettingsPane(
                            uiState = uiState,
                            imageLoader = imageLoader,
                            onFolderNameApply = onFolderNameApply,
                            onRescanWallpapers = onRescanWallpapers,
                            onRequestStoragePermission = onRequestStoragePermission,
                            onOpenAllFilesAccess = onOpenAllFilesAccess,
                            onSelectWallpaper = onSelectWallpaper,
                            onToggleSlideshow = onToggleSlideshow,
                            onSelectInterval = onSelectInterval
                        )

                        SettingsTab.LIQUID_GLASS -> LiquidGlassSettingsPane(
                            uiState = uiState,
                            onChangeBlurRadiusPx = onChangeBlurRadiusPx,
                            onChangeSphericalStrength = onChangeSphericalStrength,
                            onChangeRefractiveIndex = onChangeRefractiveIndex,
                            onChangeDispersion = onChangeDispersion,
                            onChangeBrightnessBias = onChangeBrightnessBias,
                            onChangeNoiseStrength = onChangeNoiseStrength,
                            onChangeEdgeRadialBlur = onChangeEdgeRadialBlur,
                            onChangeBottomScrimAlpha = onChangeBottomScrimAlpha,
                            onToggle24HourClock = onToggle24HourClock
                        )

                        SettingsTab.APPS -> AppsManagementPane(
                            apps = uiState.allApps,
                            onMoveApp = onMoveApp,
                            onTogglePinApp = onTogglePinApp,
                            onToggleHideApp = onToggleHideApp,
                            onResetApps = onResetApps
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    regionKey: String,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        modifier = modifier.height(40.dp),
        cornerRadius = 50.dp,
        focusScale = 1.04f,
        glassLayer = 3,
        regionKey = regionKey,
        tintColor = if (selected) PrismCyan.copy(alpha = 0.45f) else Color(0xFF0E162B),
        contentPadding = PaddingValues(horizontal = 14.dp),
        onClick = onClick
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) PrismCyan else SoftWhite,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) PureWhite else SoftWhite
            )
        }
    }
}

@Composable
private fun WallpaperSettingsPane(
    uiState: LauncherUiState,
    imageLoader: ImageLoader,
    onFolderNameApply: (String) -> Unit,
    onRescanWallpapers: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onSelectWallpaper: (Int) -> Unit,
    onToggleSlideshow: (Boolean) -> Unit,
    onSelectInterval: (Int) -> Unit
) {
    val context = LocalContext.current
    var folderInput by remember(uiState.settings.wallpaperFolderName) {
        mutableStateOf(uiState.settings.wallpaperFolderName)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = PrismCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${stringResource(R.string.wallpaper_folder_label)} · ${uiState.wallpapers.size} 张 (${stringResource(R.string.preload_status)} ${uiState.preloadedCount})",
                    style = MaterialTheme.typography.titleMedium,
                    color = PureWhite
                )
            }
            Text(
                text = uiState.wallpaperFolderPath,
                style = MaterialTheme.typography.bodyMedium,
                color = PrismCyan.copy(alpha = 0.90f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (uiState.hasRootStorageAccess) {
                    stringResource(R.string.storage_permission_granted) + " · " + stringResource(R.string.wallpaper_folder_hint)
                } else {
                    stringResource(R.string.storage_permission_missing)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (uiState.hasRootStorageAccess) MutedGlassText else PrismAmber
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!uiState.hasRootStorageAccess) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("grant_storage_permission_button"),
                        cornerRadius = 50.dp,
                        focusScale = 1.04f,
                        glassLayer = 3,
                        regionKey = "grant_storage_perm",
                        tintColor = PrismAmber.copy(alpha = 0.42f),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        onClick = onRequestStoragePermission
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LockOpen,
                                contentDescription = stringResource(R.string.grant_storage_permission),
                                tint = PrismAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.grant_storage_permission),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !uiState.hasAllFilesAccess) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("grant_all_files_button"),
                        cornerRadius = 50.dp,
                        focusScale = 1.04f,
                        glassLayer = 3,
                        regionKey = "grant_all_files",
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        onClick = onOpenAllFilesAccess
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = stringResource(R.string.grant_all_files_access),
                                tint = PrismCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.grant_all_files_access),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    singleLine = true,
                    label = { Text("根目录文件夹名 (如 Wallpapers)", style = MaterialTheme.typography.labelSmall) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrismCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("wallpaper_folder_input")
                )

                LiquidGlassSurface(
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("rescan_wallpapers_button"),
                    cornerRadius = 12.dp,
                    focusScale = 1.04f,
                    glassLayer = 3,
                    regionKey = "rescan_wallpapers",
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    onClick = {
                        if (folderInput.trim() != uiState.settings.wallpaperFolderName) {
                            onFolderNameApply(folderInput)
                        } else {
                            onRescanWallpapers()
                        }
                    }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.rescan_wallpapers),
                            tint = PrismCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (uiState.isScanningWallpapers) "扫描中..." else stringResource(R.string.rescan_wallpapers),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.wallpaper_slideshow_toggle),
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
            Switch(
                checked = uiState.settings.slideshowEnabled,
                onCheckedChange = onToggleSlideshow,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianNight,
                    checkedTrackColor = PrismCyan
                ),
                modifier = Modifier.testTag("slideshow_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.wallpaper_interval_label),
                style = MaterialTheme.typography.labelMedium,
                color = SoftWhite,
                modifier = Modifier.padding(end = 6.dp)
            )
            val intervals = listOf(5, 10, 15, 30, 60)
            intervals.forEach { sec ->
                val selected = uiState.settings.slideshowIntervalSeconds == sec
                LiquidGlassSurface(
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("interval_${sec}s"),
                    cornerRadius = 50.dp,
                    focusScale = 1.06f,
                    glassLayer = 3,
                    regionKey = "interval_$sec",
                    tintColor = if (selected) PrismCyan.copy(alpha = 0.45f) else Color(0xFF0E162B),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    onClick = { onSelectInterval(sec) }
                ) {
                    Text(
                        text = "${sec}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) PureWhite else SoftWhite
                    )
                }
            }
        }

        if (uiState.wallpapers.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                itemsIndexed(uiState.wallpapers, key = { _, item -> item.id }) { index, item ->
                    val isSelected = index == uiState.currentWallpaperIndex
                    val interactionSource = remember { MutableInteractionSource() }
                    val isFocused by interactionSource.collectIsFocusedAsState()
                    val soundEffects = LocalSoundEffectPlayer.current
                    var wasFocused by remember { mutableStateOf(false) }

                    LaunchedEffect(isFocused) {
                        if (isFocused && !wasFocused) {
                            soundEffects?.playMove()
                        }
                        wasFocused = isFocused
                    }

                    Box(
                        modifier = Modifier
                            .size(width = 132.dp, height = 74.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (isFocused || isSelected) 2.dp else 1.dp,
                                color = when {
                                    isFocused -> PrismCyan
                                    isSelected -> PrismViolet
                                    else -> Color.White.copy(alpha = 0.25f)
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = {
                                    soundEffects?.playEnter()
                                    onSelectWallpaper(index)
                                }
                            )
                            .focusable(interactionSource = interactionSource)
                            .testTag("wallpaper_thumb_$index")
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(item.file)
                                .size(264, 148)
                                .build(),
                            imageLoader = imageLoader,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(ObsidianNight.copy(alpha = 0.65f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = PureWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassSettingsPane(
    uiState: LauncherUiState,
    onChangeBlurRadiusPx: (Float) -> Unit,
    onChangeSphericalStrength: (Float) -> Unit,
    onChangeRefractiveIndex: (Float) -> Unit,
    onChangeDispersion: (Float) -> Unit,
    onChangeBrightnessBias: (Float) -> Unit,
    onChangeNoiseStrength: (Float) -> Unit,
    onChangeEdgeRadialBlur: (Float) -> Unit,
    onChangeBottomScrimAlpha: (Float) -> Unit,
    onToggle24HourClock: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GlassSliderRow(
            title = stringResource(R.string.glass_blur_radius_label),
            value = uiState.settings.glassBlurRadiusPx,
            valueRange = 0.0f..32.0f,
            step = 2.0f,
            displayValue = "${uiState.settings.glassBlurRadiusPx.roundToInt()} px",
            onValueChange = onChangeBlurRadiusPx,
            testTagPrefix = "blur_radius"
        )

        GlassSliderRow(
            title = stringResource(R.string.glass_ior_label),
            value = uiState.settings.glassRefractiveIndex,
            valueRange = 1.00f..2.00f,
            step = 0.05f,
            displayValue = String.format(Locale.US, "%.2f", uiState.settings.glassRefractiveIndex),
            onValueChange = onChangeRefractiveIndex,
            testTagPrefix = "ior"
        )

        GlassSliderRow(
            title = stringResource(R.string.glass_spherical_label),
            value = uiState.settings.glassSphericalStrength,
            valueRange = 0.0f..1.0f,
            step = 0.01f,
            displayValue = "${(uiState.settings.glassSphericalStrength * 100).roundToInt()}%",
            onValueChange = onChangeSphericalStrength,
            testTagPrefix = "spherical"
        )

        GlassSliderRow(
            title = stringResource(R.string.glass_dispersion_label),
            value = uiState.settings.glassDispersionIntensity,
            valueRange = 0.0f..1.0f,
            step = 0.05f,
            displayValue = "${(uiState.settings.glassDispersionIntensity * 100).roundToInt()}%",
            onValueChange = onChangeDispersion,
            testTagPrefix = "dispersion"
        )

        val biasPct = (uiState.settings.glassBrightnessBias * 100).roundToInt()
        val biasLabel = when {
            biasPct < 0 -> "压暗 $biasPct%"
            biasPct > 0 -> "拉亮 +$biasPct%"
            else -> "原色 0%"
        }
        GlassSliderRow(
            title = stringResource(R.string.glass_brightness_label),
            value = uiState.settings.glassBrightnessBias,
            valueRange = -0.50f..0.50f,
            step = 0.04f,
            displayValue = biasLabel,
            onValueChange = onChangeBrightnessBias,
            testTagPrefix = "brightness"
        )

        GlassSliderRow(
            title = stringResource(R.string.glass_noise_label),
            value = uiState.settings.glassNoiseStrength,
            valueRange = 0.0f..1.0f,
            step = 0.05f,
            displayValue = "${(uiState.settings.glassNoiseStrength * 100).roundToInt()}%",
            onValueChange = onChangeNoiseStrength,
            testTagPrefix = "noise"
        )

        GlassSliderRow(
            title = stringResource(R.string.glass_radial_blur_label),
            value = uiState.settings.glassEdgeRadialBlur,
            valueRange = 0.0f..1.0f,
            step = 0.05f,
            displayValue = "${(uiState.settings.glassEdgeRadialBlur * 100).roundToInt()}%",
            onValueChange = onChangeEdgeRadialBlur,
            testTagPrefix = "radial_blur"
        )

        GlassSliderRow(
            title = stringResource(R.string.wallpaper_bottom_scrim_label),
            value = uiState.settings.wallpaperBottomScrimAlpha,
            valueRange = 0.0f..1.0f,
            step = 0.05f,
            displayValue = "${(uiState.settings.wallpaperBottomScrimAlpha * 100).roundToInt()}%",
            onValueChange = onChangeBottomScrimAlpha,
            testTagPrefix = "bottom_scrim"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.clock_24h_label),
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
            Switch(
                checked = uiState.settings.use24HourClock,
                onCheckedChange = onToggle24HourClock,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianNight,
                    checkedTrackColor = PrismCyan
                ),
                modifier = Modifier.testTag("clock_24h_switch")
            )
        }
    }
}

@Composable
private fun GlassSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    displayValue: String,
    onValueChange: (Float) -> Unit,
    testTagPrefix: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
            Text(text = displayValue, style = MaterialTheme.typography.labelMedium, color = PrismCyan)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .size(36.dp)
                    .testTag("${testTagPrefix}_decrease"),
                cornerRadius = 50.dp,
                focusScale = 1.08f,
                glassLayer = 3,
                regionKey = "${testTagPrefix}_dec",
                onClick = { onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "减少 $title",
                    modifier = Modifier.size(18.dp)
                )
            }

            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                colors = SliderDefaults.colors(
                    thumbColor = PrismCyan,
                    activeTrackColor = PrismCyan,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("${testTagPrefix}_slider")
            )

            LiquidGlassSurface(
                modifier = Modifier
                    .size(36.dp)
                    .testTag("${testTagPrefix}_increase"),
                cornerRadius = 50.dp,
                focusScale = 1.08f,
                glassLayer = 3,
                regionKey = "${testTagPrefix}_inc",
                onClick = { onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "增加 $title",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AppsManagementPane(
    apps: List<LauncherApp>,
    onMoveApp: (String, Int) -> Unit,
    onTogglePinApp: (String) -> Unit,
    onToggleHideApp: (String) -> Unit,
    onResetApps: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${stringResource(R.string.app_management_title)} (${apps.size})",
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
            LiquidGlassSurface(
                modifier = Modifier
                    .height(36.dp)
                    .testTag("reset_apps_button"),
                cornerRadius = 50.dp,
                focusScale = 1.04f,
                glassLayer = 3,
                regionKey = "reset_apps_btn",
                contentPadding = PaddingValues(horizontal = 12.dp),
                onClick = onResetApps
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.reset_app_order),
                        tint = PrismRose,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.reset_app_order),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(apps, key = { it.packageName }) { app ->
                val iconBitmap = remember(app.packageName) {
                    app.iconDrawable?.let {
                        runCatching { it.toBitmap(64, 64).asImageBitmap() }.getOrNull()
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (app.isHidden) Color.White.copy(alpha = 0.03f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap,
                            contentDescription = app.label,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = app.label,
                            tint = SoftWhite,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (app.isHidden) MutedGlassText else PureWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (app.hasManifestBanner) append("TV Banner") else append("Icon Glass")
                                if (app.isPinned) append(" · 已置顶")
                                if (app.isHidden) append(" · 已隐藏")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedGlassText
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppActionChip(
                            icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            label = stringResource(R.string.move_left),
                            tint = PrismCyan,
                            regionKey = "act_left_${app.packageName}",
                            onClick = { onMoveApp(app.packageName, -1) }
                        )
                        AppActionChip(
                            icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            label = stringResource(R.string.move_right),
                            tint = PrismCyan,
                            regionKey = "act_right_${app.packageName}",
                            onClick = { onMoveApp(app.packageName, 1) }
                        )
                        AppActionChip(
                            icon = Icons.Rounded.PushPin,
                            label = if (app.isPinned) stringResource(R.string.unpin_app) else stringResource(R.string.pin_app),
                            tint = if (app.isPinned) PrismAmber else SoftWhite,
                            regionKey = "act_pin_${app.packageName}",
                            onClick = { onTogglePinApp(app.packageName) }
                        )
                        AppActionChip(
                            icon = if (app.isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            label = if (app.isHidden) stringResource(R.string.show_app) else stringResource(R.string.hide_app),
                            tint = if (app.isHidden) PrismCyan else PrismRose,
                            regionKey = "act_hide_${app.packageName}",
                            onClick = { onToggleHideApp(app.packageName) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    regionKey: String,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.size(36.dp),
        cornerRadius = 10.dp,
        focusScale = 1.08f,
        glassLayer = 3,
        regionKey = regionKey,
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

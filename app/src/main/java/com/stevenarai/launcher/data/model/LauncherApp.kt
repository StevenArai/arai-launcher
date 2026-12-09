package com.stevenarai.launcher.data.model

import android.graphics.drawable.Drawable

data class LauncherApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val bannerDrawable: Drawable?,
    val iconDrawable: Drawable?,
    val hasManifestBanner: Boolean,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val orderIndex: Int = 0
)

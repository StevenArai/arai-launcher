package com.stevenarai.launcher.data.model

import java.io.File

data class WallpaperItem(
    val id: String,
    val title: String,
    val file: File,
    val lastModified: Long,
    val fileSizeBytes: Long
)

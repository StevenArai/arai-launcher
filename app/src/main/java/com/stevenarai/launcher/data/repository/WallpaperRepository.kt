package com.stevenarai.launcher.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import com.stevenarai.launcher.R
import com.stevenarai.launcher.data.model.WallpaperItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class WallpaperScanResult(
    val items: List<WallpaperItem>,
    val scannedPath: String,
    val hasRootStorageAccess: Boolean,
    val hasAllFilesAccess: Boolean
)

class WallpaperRepository(private val context: Context) {

    private val supportedExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp")

    fun hasMediaReadPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        ) {
            return true
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            hasMediaReadPermission()
        }
    }

    @Suppress("DEPRECATION")
    fun resolveRootWallpaperDirectory(folderName: String): File {
        val sanitized = folderName.trim().trim('/').ifBlank { "Wallpapers" }
        val sdcardRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        return if (sdcardRoot != null) {
            File(sdcardRoot, sanitized)
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, sanitized)
        }
    }

    private fun resolveAppFallbackDirectory(folderName: String): File {
        val sanitized = folderName.trim().trim('/').ifBlank { "Wallpapers" }
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val target = File(baseDir, sanitized)
        if (!target.exists()) target.mkdirs()
        return target
    }

    suspend fun scanWallpapers(folderName: String, allowSeed: Boolean): WallpaperScanResult =
        withContext(Dispatchers.IO) {
            val hasReadPerm = hasMediaReadPermission()
            val hasAllFiles = hasAllFilesAccess()
            val rootDir = resolveRootWallpaperDirectory(folderName)

            val rootItems = if (hasReadPerm) {
                if (!rootDir.exists() && canWriteToRootDirectory()) {
                    rootDir.mkdirs()
                }
                if (allowSeed && canWriteToRootDirectory()) {
                    seedDefaultWallpapersIfNeeded(rootDir)
                }
                scanDirectory(rootDir)
            } else {
                emptyList()
            }

            // If root folder has no readable images yet (e.g. awaiting permission or empty folder),
            // keep the launcher visually alive using the app-scoped seeded folder
            val finalItems = if (rootItems.isNotEmpty()) {
                rootItems
            } else {
                val fallbackDir = resolveAppFallbackDirectory(folderName)
                if (allowSeed) {
                    seedDefaultWallpapersIfNeeded(fallbackDir)
                }
                scanDirectory(fallbackDir)
            }

            WallpaperScanResult(
                items = finalItems,
                scannedPath = rootDir.absolutePath,
                hasRootStorageAccess = hasReadPerm,
                hasAllFilesAccess = hasAllFiles
            )
        }

    private fun canWriteToRootDirectory(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun scanDirectory(directory: File): List<WallpaperItem> {
        if (!directory.exists() || !directory.isDirectory) return emptyList()

        val collected = mutableListOf<File>()
        val topEntries = directory.listFiles()?.toList().orEmpty()
        for (entry in topEntries) {
            if (entry.isFile && isSupportedImage(entry)) {
                collected.add(entry)
            } else if (entry.isDirectory) {
                entry.listFiles()
                    ?.filter { it.isFile && isSupportedImage(it) }
                    ?.let { collected.addAll(it) }
            }
        }

        return collected
            .sortedBy { it.name.lowercase() }
            .map { file ->
                val rawTitle = file.nameWithoutExtension
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
                WallpaperItem(
                    id = "${file.absolutePath}_${file.lastModified()}",
                    title = rawTitle.ifBlank { file.name },
                    file = file,
                    lastModified = file.lastModified(),
                    fileSizeBytes = file.length()
                )
            }
    }

    private fun isSupportedImage(file: File): Boolean {
        val ext = file.extension.lowercase()
        return ext in supportedExtensions && file.length() > 0L
    }

    private fun seedDefaultWallpapersIfNeeded(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) return
        val existingImages = directory.listFiles()?.any { it.isFile && isSupportedImage(it) } == true
        val seedMarker = File(directory, ".liquid_seeded")
        if (existingImages || seedMarker.exists()) return

        val bundled = listOf(
            "01_aurora_glass.jpg" to R.drawable.img_wallpaper_aurora,
            "02_prism_waves.jpg" to R.drawable.img_wallpaper_prism,
            "03_alpine_dusk.jpg" to R.drawable.img_wallpaper_alpine,
            "04_cosmic_nebula.jpg" to R.drawable.img_wallpaper_nebula
        )

        bundled.forEach { (filename, resId) ->
            val outFile = File(directory, filename)
            if (!outFile.exists()) {
                runCatching {
                    val bitmap = BitmapFactory.decodeResource(context.resources, resId)
                    if (bitmap != null) {
                        FileOutputStream(outFile).use { stream ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
                        }
                        bitmap.recycle()
                    }
                }
            }
        }

        runCatching {
            seedMarker.writeText("seeded")
        }
    }
}

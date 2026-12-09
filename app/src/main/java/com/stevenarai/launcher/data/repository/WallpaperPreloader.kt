package com.stevenarai.launcher.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import com.stevenarai.launcher.data.model.WallpaperItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class WallpaperPreloader(private val context: Context) {

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "wallpaper_disk_cache"))
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }

    // LruCache of decoded 1280x720 Bitmaps ready for zero-latency OpenGL ES 2.0 texture upload
    private val decodedWallpaperCache = object : LruCache<String, Bitmap>(6) {
        override fun entryRemoved(
            evicted: Boolean,
            key: String?,
            oldValue: Bitmap?,
            newValue: Bitmap?
        ) {
            // Let GC collect evicted bitmaps rather than recycling mid-GL-upload
        }
    }

    fun preloadThumbnails(items: List<WallpaperItem>, currentIndex: Int) {
        if (items.isEmpty()) return
        val indices = listOf(
            currentIndex,
            (currentIndex + 1) % items.size,
            (currentIndex + 2) % items.size,
            (currentIndex - 1 + items.size) % items.size
        ).distinct()

        for (index in indices) {
            val item = items[index]
            val request = ImageRequest.Builder(context)
                .data(item.file)
                .size(264, 148)
                .scale(Scale.FILL)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .build()
            imageLoader.enqueue(request)
        }
    }

    suspend fun getOrDecodeWallpaperBitmap(item: WallpaperItem): Bitmap? {
        decodedWallpaperCache.get(item.id)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            val decoded = decodeSampledBitmap(item.file, targetWidth = 1280, targetHeight = 720)
                ?: return@withContext null
            decodedWallpaperCache.put(item.id, decoded)
            decoded
        }
    }

    suspend fun preloadUpcomingBitmaps(items: List<WallpaperItem>, currentIndex: Int): Int {
        if (items.isEmpty()) return 0
        val indices = listOf(
            (currentIndex + 1) % items.size,
            (currentIndex + 2) % items.size,
            (currentIndex - 1 + items.size) % items.size
        ).distinct()

        var readyCount = if (decodedWallpaperCache.get(items[currentIndex].id) != null) 1 else 0
        for (index in indices) {
            val bmp = getOrDecodeWallpaperBitmap(items[index])
            if (bmp != null) readyCount++
        }
        return readyCount.coerceAtMost(items.size)
    }

    private fun decodeSampledBitmap(file: File, targetWidth: Int, targetHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while ((bounds.outWidth / inSampleSize) > targetWidth * 2 &&
            (bounds.outHeight / inSampleSize) > targetHeight * 2
        ) {
            inSampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null

        // Clamp oversized images cleanly so GPU texture upload stays fast on Android 5.0 TVs
        return if (raw.width > targetWidth * 1.5f || raw.height > targetHeight * 1.5f) {
            val ratio = minOf(
                targetWidth.toFloat() / raw.width.toFloat(),
                targetHeight.toFloat() / raw.height.toFloat()
            )
            val scaledW = (raw.width * ratio).toInt().coerceAtLeast(1)
            val scaledH = (raw.height * ratio).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(raw, scaledW, scaledH, true)
            if (scaled !== raw) raw.recycle()
            scaled
        } else {
            raw
        }
    }
}

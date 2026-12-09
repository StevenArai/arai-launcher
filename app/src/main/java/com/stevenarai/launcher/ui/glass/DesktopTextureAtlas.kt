package com.stevenarai.launcher.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.opengl.GLES20
import android.opengl.GLUtils
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import com.stevenarai.launcher.R

enum class GlIconKind {
    PLAY,
    PAUSE,
    NEXT,
    EDIT,
    CHECK,
    SETTINGS,
    PIN,
    HIDE,
    ARROW_LEFT,
    ARROW_RIGHT,
    SPINNER
}

class DesktopTextureAtlas(private val context: Context) {

    private val outfitTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    }
    private val jakartaTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }

    private val textureCache = HashMap<String, GlTextureEntry>()
    private var clockTexEntry: GlTextureEntry? = null
    private var lastClockKey: String = ""
    private var hintTexEntry: GlTextureEntry? = null
    private var lastHintKey: String = ""

    data class GlTextureEntry(
        val texId: Int,
        val width: Int,
        val height: Int
    )

    fun getOrCreateAppBanner(packageName: String, drawable: Drawable): GlTextureEntry {
        val key = "banner_$packageName"
        textureCache[key]?.let { return it }
        val bmp = runCatching {
            val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(480) ?: 320
            val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(270) ?: 180
            drawable.toBitmap(w, h, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: createFallbackBitmap(320, 180)
        return uploadNewTexture(key, bmp)
    }

    fun getOrCreateAppIcon(packageName: String, drawable: Drawable?): GlTextureEntry {
        val key = "icon_${packageName}_shadow"
        textureCache[key]?.let { return it }
        val rawBmp = drawable?.let {
            runCatching {
                val w = it.intrinsicWidth.takeIf { iw -> iw > 0 }?.coerceIn(96, 192) ?: 128
                val h = it.intrinsicHeight.takeIf { ih -> ih > 0 }?.coerceIn(96, 192) ?: 128
                it.toBitmap(w, h, Bitmap.Config.ARGB_8888)
            }.getOrNull()
        } ?: rasterizeIcon(GlIconKind.SETTINGS, 128, 0xFFF8FAFC.toInt())

        // Pad slightly and add soft ambient shadow behind icon so unfocused icons stay legible
        val pad = 12
        val outW = rawBmp.width + pad * 2
        val outH = rawBmp.height + pad * 2
        val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55070B14
            setShadowLayer(10f, 0f, 4f, 0xAA070B14.toInt())
        }
        val radius = outW * 0.18f
        canvas.drawRoundRect(
            RectF(pad.toFloat(), pad.toFloat(), (outW - pad).toFloat(), (outH - pad).toFloat()),
            radius,
            radius,
            shadowPaint
        )
        canvas.drawBitmap(rawBmp, pad.toFloat(), pad.toFloat(), null)
        rawBmp.recycle()
        return uploadNewTexture(key, outBmp)
    }

    fun getOrCreateAppLabel(packageName: String, label: String, widthPx: Int, heightPx: Int): GlTextureEntry {
        val key = "label_${packageName}_${label}_${widthPx}x${heightPx}"
        textureCache[key]?.let { return it }

        val w = widthPx.coerceAtLeast(32)
        val h = heightPx.coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(jakartaTypeface, Typeface.BOLD)
            color = 0xFFF8FAFC.toInt()
            textSize = h * 0.62f
            setShadowLayer(6f, 0f, 2f, 0xCC070B14.toInt())
        }
        val ellipsized = TextUtils.ellipsize(label, paint, w - 8f, TextUtils.TruncateAt.END).toString()
        val textW = paint.measureText(ellipsized)
        val fm = paint.fontMetrics
        val baseline = (h - (fm.descent + fm.ascent)) * 0.5f
        canvas.drawText(ellipsized, (w - textW) * 0.5f, baseline, paint)

        return uploadNewTexture(key, bmp)
    }

    fun getOrCreateLaunchHeroBanner(
        packageName: String,
        bannerDrawable: Drawable?,
        iconDrawable: Drawable?,
        hasManifestBanner: Boolean
    ): GlTextureEntry {
        if (hasManifestBanner && bannerDrawable != null) {
            return getOrCreateAppBanner(packageName, bannerDrawable)
        }
        val key = "hero_banner_$packageName"
        textureCache[key]?.let { return it }

        val w = 480
        val h = 270
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF1A294B.toInt(), 0xFF0E162B.toInt(), 0xFF16203C.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.RadialGradient(
                w * 0.5f, h * 0.5f, h * 0.65f,
                intArrayOf(0x445CE1E6, 0x188B5CF6, 0x00000000),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.5f, h * 0.5f, h * 0.65f, glowPaint)

        val iconBmp = iconDrawable?.let {
            runCatching { it.toBitmap(144, 144, Bitmap.Config.ARGB_8888) }.getOrNull()
        } ?: rasterizeIcon(GlIconKind.SETTINGS, 144, 0xFFF8FAFC.toInt())

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66070B14
            setShadowLayer(18f, 0f, 8f, 0xCC070B14.toInt())
        }
        val iconLeft = (w - iconBmp.width) * 0.5f
        val iconTop = (h - iconBmp.height) * 0.5f
        canvas.drawRoundRect(
            RectF(iconLeft, iconTop, iconLeft + iconBmp.width, iconTop + iconBmp.height),
            28f, 28f, shadowPaint
        )
        canvas.drawBitmap(iconBmp, iconLeft, iconTop, null)
        iconBmp.recycle()

        return uploadNewTexture(key, bmp)
    }

    fun getOrCreateHeroAppTitle(packageName: String, label: String, widthPx: Int, heightPx: Int): GlTextureEntry {
        val key = "hero_title_${packageName}_${label}_${widthPx}x${heightPx}"
        textureCache[key]?.let { return it }

        val w = widthPx.coerceAtLeast(120)
        val h = heightPx.coerceAtLeast(36)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(outfitTypeface, Typeface.BOLD)
            color = 0xFFF8FAFC.toInt()
            textSize = h * 0.66f
            setShadowLayer(12f, 0f, 4f, 0xCC070B14.toInt())
        }
        val ellipsized = TextUtils.ellipsize(label, paint, w - 8f, TextUtils.TruncateAt.END).toString()
        val fm = paint.fontMetrics
        val baseline = (h - (fm.descent + fm.ascent)) * 0.5f
        canvas.drawText(ellipsized, 2f, baseline, paint)

        return uploadNewTexture(key, bmp)
    }

    fun getOrCreateLaunchingStatusText(text: String, widthPx: Int, heightPx: Int): GlTextureEntry {
        val key = "launch_status_${text}_${widthPx}x${heightPx}"
        textureCache[key]?.let { return it }

        val w = widthPx.coerceAtLeast(80)
        val h = heightPx.coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(jakartaTypeface, Typeface.NORMAL)
            color = 0xE6E2E8F0.toInt()
            textSize = h * 0.62f
            setShadowLayer(6f, 0f, 2f, 0xCC070B14.toInt())
        }
        val fm = paint.fontMetrics
        val baseline = (h - (fm.descent + fm.ascent)) * 0.5f
        canvas.drawText(text, 2f, baseline, paint)

        return uploadNewTexture(key, bmp)
    }

    fun getOrCreatePillContent(
        key: String,
        icon: GlIconKind,
        text: String?,
        accentColor: Int,
        widthPx: Int,
        heightPx: Int
    ): GlTextureEntry {
        val fullKey = "pill_${key}_${text.orEmpty()}_${accentColor}_${widthPx}x${heightPx}"
        textureCache[fullKey]?.let { return it }

        val w = widthPx.coerceAtLeast(24)
        val h = heightPx.coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val iconSize = (h * 0.46f).toInt().coerceAtLeast(16)
        val iconBmp = rasterizeIcon(icon, iconSize, accentColor)

        if (text.isNullOrBlank()) {
            canvas.drawBitmap(
                iconBmp,
                (w - iconSize) * 0.5f,
                (h - iconSize) * 0.5f,
                null
            )
            iconBmp.recycle()
        } else {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(jakartaTypeface, Typeface.BOLD)
                color = 0xFFF8FAFC.toInt()
                textSize = h * 0.34f
                setShadowLayer(6f, 0f, 2f, 0xCC070B14.toInt())
            }
            val textW = paint.measureText(text)
            val gap = h * 0.16f
            val totalW = iconSize + gap + textW
            val startX = (w - totalW) * 0.5f
            canvas.drawBitmap(iconBmp, startX, (h - iconSize) * 0.5f, null)
            iconBmp.recycle()
            val fm = paint.fontMetrics
            val baseline = (h - (fm.descent + fm.ascent)) * 0.5f
            canvas.drawText(text, startX + iconSize + gap, baseline, paint)
        }

        return uploadNewTexture(fullKey, bmp)
    }

    fun getOrCreateIcon(kind: GlIconKind, sizePx: Int, color: Int): GlTextureEntry {
        val key = "vec_${kind.name}_${sizePx}_$color"
        textureCache[key]?.let { return it }
        return uploadNewTexture(key, rasterizeIcon(kind, sizePx, color))
    }

    fun getOrUpdateClockTexture(
        timeText: String,
        periodText: String,
        dateText: String,
        subtitleText: String,
        widthPx: Int,
        heightPx: Int
    ): GlTextureEntry {
        val key = "$timeText|$periodText|$dateText|$subtitleText|${widthPx}x${heightPx}"
        val existing = clockTexEntry
        if (existing != null && key == lastClockKey) {
            return existing
        }

        val w = widthPx.coerceAtLeast(100)
        val h = heightPx.coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val padH = w * 0.065f
        val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(outfitTypeface, Typeface.BOLD)
            color = 0xFFF8FAFC.toInt()
            textSize = h * 0.56f
            setShadowLayer(8f, 0f, 2.5f, 0xCC070B14.toInt())
        }
        val timeW = timePaint.measureText(timeText)
        val timeFm = timePaint.fontMetrics
        val timeBaseline = (h - (timeFm.descent + timeFm.ascent)) * 0.5f
        canvas.drawText(timeText, padH, timeBaseline, timePaint)

        var rightCursor = padH + timeW + w * 0.025f
        if (periodText.isNotBlank()) {
            val periodPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(jakartaTypeface, Typeface.BOLD)
                color = 0xFF5CE1E6.toInt()
                textSize = h * 0.22f
                setShadowLayer(6f, 0f, 2f, 0xCC070B14.toInt())
            }
            canvas.drawText(periodText, rightCursor, timeBaseline, periodPaint)
            rightCursor += periodPaint.measureText(periodText) + w * 0.025f
        }

        val availMetaW = (w - rightCursor - padH * 0.5f).coerceAtLeast(40f)
        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(jakartaTypeface, Typeface.BOLD)
            color = 0xEEEDF2FF.toInt()
            textSize = h * 0.24f
            setShadowLayer(6f, 0f, 2f, 0xCC070B14.toInt())
        }
        val clippedDate = TextUtils.ellipsize(dateText, datePaint, availMetaW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedDate, rightCursor, h * 0.44f, datePaint)

        if (subtitleText.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = jakartaTypeface
                color = 0xCCDFE7F5.toInt()
                textSize = h * 0.18f
                setShadowLayer(5f, 0f, 1.5f, 0xCC070B14.toInt())
            }
            val clippedSub = TextUtils.ellipsize(subtitleText, subPaint, availMetaW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(clippedSub, rightCursor, h * 0.72f, subPaint)
        }

        val entry = if (existing != null) {
            reuploadTexture(existing.texId, bmp)
        } else {
            val texId = createGlTexture(bmp)
            GlTextureEntry(texId, w, h)
        }
        clockTexEntry = entry
        lastClockKey = key
        return entry
    }

    fun getOrUpdateHintTexture(
        text: String,
        textColor: Int,
        widthPx: Int,
        heightPx: Int
    ): GlTextureEntry {
        val key = "$text|$textColor|${widthPx}x${heightPx}"
        val existing = hintTexEntry
        if (existing != null && key == lastHintKey) return existing

        val w = widthPx.coerceAtLeast(80)
        val h = heightPx.coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = jakartaTypeface
            color = textColor
            textSize = h * 0.50f
        }
        val clipped = TextUtils.ellipsize(text, paint, w - 16f, TextUtils.TruncateAt.END).toString()
        val textW = paint.measureText(clipped)
        val fm = paint.fontMetrics
        val baseline = (h - (fm.descent + fm.ascent)) * 0.5f
        canvas.drawText(clipped, (w - textW) * 0.5f, baseline, paint)

        val entry = if (existing != null) {
            reuploadTexture(existing.texId, bmp)
        } else {
            GlTextureEntry(createGlTexture(bmp), w, h)
        }
        hintTexEntry = entry
        lastHintKey = key
        return entry
    }

    fun releaseAll() {
        val ids = textureCache.values.map { it.texId }.toMutableList()
        clockTexEntry?.let { ids.add(it.texId) }
        hintTexEntry?.let { ids.add(it.texId) }
        if (ids.isNotEmpty()) {
            val arr = ids.toIntArray()
            GLES20.glDeleteTextures(arr.size, arr, 0)
        }
        textureCache.clear()
        clockTexEntry = null
        hintTexEntry = null
        lastClockKey = ""
        lastHintKey = ""
    }

    private fun uploadNewTexture(key: String, bitmap: Bitmap): GlTextureEntry {
        val entry = GlTextureEntry(createGlTexture(bitmap), bitmap.width, bitmap.height)
        textureCache[key] = entry
        return entry
    }

    private fun createGlTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        return texId
    }

    private fun reuploadTexture(texId: Int, bitmap: Bitmap): GlTextureEntry {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        val w = bitmap.width
        val h = bitmap.height
        bitmap.recycle()
        return GlTextureEntry(texId, w, h)
    }

    private fun createFallbackBitmap(w: Int, h: Int): Bitmap {
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    private fun rasterizeIcon(kind: GlIconKind, size: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = size.toFloat()
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = s * 0.11f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }

        when (kind) {
            GlIconKind.PLAY -> {
                val path = Path().apply {
                    moveTo(s * 0.28f, s * 0.20f)
                    lineTo(s * 0.80f, s * 0.50f)
                    lineTo(s * 0.28f, s * 0.80f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
            }
            GlIconKind.PAUSE -> {
                canvas.drawRoundRect(RectF(s * 0.24f, s * 0.22f, s * 0.42f, s * 0.78f), s * 0.06f, s * 0.06f, fillPaint)
                canvas.drawRoundRect(RectF(s * 0.58f, s * 0.22f, s * 0.76f, s * 0.78f), s * 0.06f, s * 0.06f, fillPaint)
            }
            GlIconKind.NEXT -> {
                val path = Path().apply {
                    moveTo(s * 0.20f, s * 0.22f)
                    lineTo(s * 0.62f, s * 0.50f)
                    lineTo(s * 0.20f, s * 0.78f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
                canvas.drawRoundRect(RectF(s * 0.68f, s * 0.24f, s * 0.80f, s * 0.76f), s * 0.04f, s * 0.04f, fillPaint)
            }
            GlIconKind.EDIT -> {
                val path = Path().apply {
                    moveTo(s * 0.22f, s * 0.78f)
                    lineTo(s * 0.26f, s * 0.60f)
                    lineTo(s * 0.68f, s * 0.18f)
                    lineTo(s * 0.82f, s * 0.32f)
                    lineTo(s * 0.40f, s * 0.74f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
            }
            GlIconKind.CHECK -> {
                val path = Path().apply {
                    moveTo(s * 0.20f, s * 0.52f)
                    lineTo(s * 0.42f, s * 0.74f)
                    lineTo(s * 0.82f, s * 0.28f)
                }
                canvas.drawPath(path, strokePaint)
            }
            GlIconKind.SETTINGS -> {
                canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.22f, strokePaint)
                for (i in 0 until 8) {
                    canvas.save()
                    canvas.rotate(i * 45f, s * 0.5f, s * 0.5f)
                    canvas.drawRoundRect(
                        RectF(s * 0.45f, s * 0.10f, s * 0.55f, s * 0.23f),
                        s * 0.03f,
                        s * 0.03f,
                        fillPaint
                    )
                    canvas.restore()
                }
            }
            GlIconKind.PIN -> {
                canvas.drawCircle(s * 0.5f, s * 0.34f, s * 0.22f, fillPaint)
                canvas.drawLine(s * 0.5f, s * 0.48f, s * 0.5f, s * 0.86f, strokePaint)
            }
            GlIconKind.HIDE -> {
                canvas.drawOval(RectF(s * 0.14f, s * 0.30f, s * 0.86f, s * 0.70f), strokePaint)
                canvas.drawLine(s * 0.20f, s * 0.80f, s * 0.80f, s * 0.20f, strokePaint)
            }
            GlIconKind.ARROW_LEFT -> {
                val path = Path().apply {
                    moveTo(s * 0.65f, s * 0.22f)
                    lineTo(s * 0.32f, s * 0.50f)
                    lineTo(s * 0.65f, s * 0.78f)
                }
                canvas.drawPath(path, strokePaint)
            }
            GlIconKind.ARROW_RIGHT -> {
                val path = Path().apply {
                    moveTo(s * 0.35f, s * 0.22f)
                    lineTo(s * 0.68f, s * 0.50f)
                    lineTo(s * 0.35f, s * 0.78f)
                }
                canvas.drawPath(path, strokePaint)
            }
            GlIconKind.SPINNER -> {
                val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = (color and 0x00FFFFFF) or 0x33000000
                    style = Paint.Style.STROKE
                    strokeWidth = s * 0.12f
                }
                val inset = s * 0.16f
                val oval = RectF(inset, inset, s - inset, s - inset)
                canvas.drawOval(oval, trackPaint)

                val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    style = Paint.Style.STROKE
                    strokeWidth = s * 0.12f
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawArc(oval, -90f, 250f, false, arcPaint)
            }
        }
        return bmp
    }
}

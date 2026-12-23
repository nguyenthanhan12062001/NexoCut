package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.nexo.tool.core.model.EpisodeBadgeJobSpec
import com.nexo.tool.core.model.EpisodeBadgePosition
import com.nexo.tool.core.model.EpisodeBadgeTemplate
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Renders crisp episode number badges onto full-resolution cover or first-frame bitmaps
 * across all 10 Studio templates, with optional loose JPG publishing for TikTok cover pickers.
 */
internal object EpisodeBadgeRenderer {

    private const val MAX_FRAME_SIDE_PX = 1280

    fun resolveCoverBitmap(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        customCoverUri: String?,
        badgeSpec: EpisodeBadgeJobSpec?,
        fallbackThumbUri: String? = null
    ): Bitmap? {
        val activeBadge = badgeSpec?.takeIf { it.config.enabled }
        val baseBitmap = when {
            !customCoverUri.isNullOrBlank() -> Id3CoverEmbedder.loadCoverBitmap(context, customCoverUri)
            activeBadge != null -> extractHighResFirstFrame(context, sourceUri, startUs)
                ?: fallbackThumbUri?.let { Id3CoverEmbedder.loadCoverBitmap(context, it) }
            else -> null
        } ?: return null

        if (activeBadge == null) return baseBitmap
        val badged = renderBadgeOntoBitmap(baseBitmap, activeBadge)
        if (badged !== baseBitmap) baseBitmap.recycle()
        return badged
    }

    fun compressToJpeg(bitmap: Bitmap, quality: Int = 92): ByteArray =
        ByteArrayOutputStream(64 * 1024).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 98), out)
            out.toByteArray()
        }

    fun saveLooseCoverJpg(
        context: Context,
        videoDisplayName: String,
        jpegBytes: ByteArray,
        customOutputTreeUri: String?,
        checkCancelled: () -> Unit
    ) {
        if (jpegBytes.isEmpty()) return
        val stem = videoDisplayName.substringBeforeLast('.').ifBlank { "nexocut_cover" }
        val jpgName = "${stem}_cover.jpg"
        val tempDir = File(context.cacheDir, "saf_export").apply { mkdirs() }
        val tmpFile = File(tempDir, ".${System.nanoTime()}_$jpgName.tmp")
        try {
            tmpFile.writeBytes(jpegBytes)
            AppStorageManager.saveLooseCoverJpgFile(
                context = context,
                sourceFile = tmpFile,
                displayName = jpgName,
                customOutputTreeUri = customOutputTreeUri,
                checkCancelled = checkCancelled
            )
        } finally {
            tmpFile.delete()
        }
    }

    fun renderBadgeOntoBitmap(source: Bitmap, spec: EpisodeBadgeJobSpec): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(
            source.width.coerceAtLeast(1),
            source.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        ).also { fallback -> Canvas(fallback).drawBitmap(source, 0f, 0f, null) }
        val canvas = Canvas(out)
        val cfg = spec.config
        val label = spec.resolveLabel()
        val shortSide = minOf(out.width, out.height).coerceAtLeast(120).toFloat()
        val scale = cfg.size.scaleFactor
        val baseFontPx = (shortSide * 0.068f * scale).coerceIn(18f, 180f)
        val marginX = out.width * 0.055f
        // Respect TikTok safe bottom margin when positioned at the bottom corners
        val marginTop = out.height * 0.065f
        val marginBottom = out.height * 0.12f

        val bgColor = cfg.resolvedBgArgb
        val textColor = cfg.resolvedTextArgb
        val accentColor = cfg.template.defaultAccentArgb
        val useCustomBg = cfg.bgColorArgb != null

        val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = if (cfg.template == EpisodeBadgeTemplate.BIG_POSTER) baseFontPx * 1.45f else baseFontPx
            typeface = Typeface.create(
                if (cfg.template == EpisodeBadgeTemplate.PROGRESS_FRACTION ||
                    cfg.template == EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP
                ) Typeface.MONOSPACE else Typeface.SANS_SERIF,
                Typeface.BOLD
            )
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (cfg.textColorArgb != null) textColor else accentColor
            textSize = (baseFontPx * 0.46f).coerceIn(12f, 80f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.14f
        }

        val padH = baseFontPx * 0.52f
        val padV = baseFontPx * 0.28f
        val textW = primaryPaint.measureText(label.primaryText)
        val subW = if (label.secondaryText.isNotEmpty() && cfg.template == EpisodeBadgeTemplate.BIG_POSTER) {
            subPaint.measureText(label.secondaryText)
        } else 0f
        val fm = primaryPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val subFm = subPaint.fontMetrics
        val subH = if (label.secondaryText.isNotEmpty() && cfg.template == EpisodeBadgeTemplate.BIG_POSTER) {
            (subFm.descent - subFm.ascent) + baseFontPx * 0.08f
        } else 0f
        val barExtra = if (cfg.template == EpisodeBadgeTemplate.PROGRESS_FRACTION) baseFontPx * 0.24f else 0f

        val badgeW = maxOf(textW, subW) + padH * 2f
        val badgeH = textH + subH + barExtra + padV * 2f

        val left = when (cfg.position) {
            EpisodeBadgePosition.TOP_LEFT, EpisodeBadgePosition.BOTTOM_LEFT -> marginX
            EpisodeBadgePosition.TOP_RIGHT, EpisodeBadgePosition.BOTTOM_RIGHT -> out.width - marginX - badgeW
            EpisodeBadgePosition.CENTER -> (out.width - badgeW) / 2f
        }.coerceIn(0f, (out.width - badgeW).coerceAtLeast(0f))
        val top = when (cfg.position) {
            EpisodeBadgePosition.TOP_LEFT, EpisodeBadgePosition.TOP_RIGHT -> marginTop
            EpisodeBadgePosition.BOTTOM_LEFT, EpisodeBadgePosition.BOTTOM_RIGHT -> out.height - marginBottom - badgeH
            EpisodeBadgePosition.CENTER -> (out.height - badgeH) / 2f
        }.coerceIn(0f, (out.height - badgeH).coerceAtLeast(0f))

        val rect = RectF(left, top, left + badgeW, top + badgeH)
        val radius = when (cfg.template) {
            EpisodeBadgeTemplate.MINIMAL_PILL,
            EpisodeBadgeTemplate.STUDIO_GRADIENT,
            EpisodeBadgeTemplate.GLASS_BADGE -> badgeH / 2f
            EpisodeBadgeTemplate.CRIMSON_TAG,
            EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP -> baseFontPx * 0.14f
            else -> baseFontPx * 0.26f
        }

        drawTemplateBackground(canvas, cfg.template, rect, radius, bgColor, accentColor, useCustomBg, baseFontPx)

        val centerX = rect.centerX()
        primaryPaint.textAlign = Paint.Align.CENTER
        if (cfg.template == EpisodeBadgeTemplate.CORNER_TEXT) {
            primaryPaint.setShadowLayer(baseFontPx * 0.22f, 0f, baseFontPx * 0.08f, Color.argb(210, 0, 0, 0))
        }
        if (cfg.template == EpisodeBadgeTemplate.BIG_POSTER && label.secondaryText.isNotEmpty()) {
            subPaint.textAlign = Paint.Align.CENTER
            val subBaseline = rect.top + padV - subFm.ascent
            canvas.drawText(label.secondaryText, centerX, subBaseline, subPaint)
            val mainBaseline = rect.top + padV + subH - fm.ascent
            canvas.drawText(label.primaryText, centerX, mainBaseline, primaryPaint)
        } else {
            val mainBaseline = rect.top + padV - fm.ascent
            canvas.drawText(label.primaryText, centerX, mainBaseline, primaryPaint)
        }

        if (cfg.template == EpisodeBadgeTemplate.PROGRESS_FRACTION) {
            val barPadX = padH * 0.7f
            val barH = (baseFontPx * 0.10f).coerceAtLeast(3f)
            val barTop = rect.bottom - padV - barH * 0.5f
            val trackRect = RectF(rect.left + barPadX, barTop, rect.right - barPadX, barTop + barH)
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
            canvas.drawRoundRect(trackRect, barH / 2f, barH / 2f, trackPaint)
            val fillRight = trackRect.left + trackRect.width() * label.progressRatio
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    trackRect.left, barTop, trackRect.right, barTop,
                    0xFF7C5CFF.toInt(), 0xFF2DD4BF.toInt(), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(RectF(trackRect.left, barTop, fillRight, barTop + barH), barH / 2f, barH / 2f, fillPaint)
        }
        return out
    }

    private fun drawTemplateBackground(
        canvas: Canvas,
        template: EpisodeBadgeTemplate,
        rect: RectF,
        radius: Float,
        bgColor: Int,
        accentColor: Int,
        useCustomBg: Boolean,
        baseFontPx: Float
    ) {
        if (template == EpisodeBadgeTemplate.CORNER_TEXT && !useCustomBg) return
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        if (template == EpisodeBadgeTemplate.STUDIO_GRADIENT && !useCustomBg) {
            bgPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                0xFF7C5CFF.toInt(), 0xFF2DD4BF.toInt(), Shader.TileMode.CLAMP
            )
        } else {
            bgPaint.color = bgColor
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val strokePx = (baseFontPx * 0.055f).coerceAtLeast(2f)
        when (template) {
            EpisodeBadgeTemplate.GLASS_BADGE -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx
                    color = Color.argb(175, 255, 255, 255)
                }
                canvas.drawRoundRect(rect, radius, radius, p)
            }
            EpisodeBadgeTemplate.NEON_FRAME -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx * 1.4f
                    color = accentColor
                    setShadowLayer(strokePx * 3f, 0f, 0f, accentColor)
                }
                canvas.drawRoundRect(rect, radius, radius, p)
            }
            EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP -> {
                val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx
                    color = accentColor
                }
                canvas.drawRoundRect(rect, radius, radius, outer)
                val inset = strokePx * 2.1f
                val inner = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                outer.strokeWidth = (strokePx * 0.55f).coerceAtLeast(1f)
                outer.alpha = 180
                canvas.drawRoundRect(inner, (radius - inset).coerceAtLeast(2f), (radius - inset).coerceAtLeast(2f), outer)
            }
            else -> Unit
        }
    }

    private fun extractHighResFirstFrame(context: Context, sourceUri: Uri, startUs: Long): Bitmap? =
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                if (sourceUri.scheme == "file" && !sourceUri.path.isNullOrBlank()) {
                    retriever.setDataSource(sourceUri.path)
                } else {
                    retriever.setDataSource(context, sourceUri)
                }
                val safeUs = startUs.coerceAtLeast(0L)
                val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, MAX_FRAME_SIDE_PX, MAX_FRAME_SIDE_PX)
                        ?: retriever.getScaledFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_NEXT_SYNC, MAX_FRAME_SIDE_PX, MAX_FRAME_SIDE_PX)
                        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_NEXT_SYNC)
                        ?: retriever.getFrameAtTime(-1L)
                } else {
                    retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_NEXT_SYNC)
                        ?: retriever.getFrameAtTime(-1L)
                } ?: return@runCatching null
                val maxSide = maxOf(raw.width, raw.height)
                if (maxSide > MAX_FRAME_SIDE_PX) {
                    val ratio = MAX_FRAME_SIDE_PX.toFloat() / maxSide.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * ratio).toInt().coerceAtLeast(1),
                        (raw.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()
}

package com.nexo.tool.core.model

/**
 * Pure Kotlin models for automatic episode number overlays on video covers & thumbnails
 * (zero android.* imports).
 */
enum class EpisodeBadgeTemplate(
    val storageKey: String,
    val defaultBgArgb: Int,
    val defaultTextArgb: Int,
    val defaultAccentArgb: Int
) {
    MINIMAL_PILL("minimal_pill", 0xCC0F172A.toInt(), 0xFFFFFFFF.toInt(), 0xFF94A3B8.toInt()),
    GLASS_BADGE("glass_badge", 0x7A1E293B.toInt(), 0xFFFFFFFF.toInt(), 0xB3FFFFFF.toInt()),
    CORNER_TEXT("corner_text", 0x00000000, 0xFFFFFFFF.toInt(), 0xFF000000.toInt()),
    STUDIO_GRADIENT("studio_gradient", 0xFF7C5CFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF2DD4BF.toInt()),
    YELLOW_PUNCH("yellow_punch", 0xFFFACC15.toInt(), 0xFF0F172A.toInt(), 0xFFEAB308.toInt()),
    CRIMSON_TAG("crimson_tag", 0xFFEF4444.toInt(), 0xFFFFFFFF.toInt(), 0xFF991B1B.toInt()),
    NEON_FRAME("neon_frame", 0xE60D1017.toInt(), 0xFF5EEAD4.toInt(), 0xFF2DD4BF.toInt()),
    BIG_POSTER("big_poster", 0xB30D1017.toInt(), 0xFFFFFFFF.toInt(), 0xFF2DD4BF.toInt()),
    DOUBLE_BORDER_STAMP("double_stamp", 0xCC111827.toInt(), 0xFFF8FAFC.toInt(), 0xFFF59E0B.toInt()),
    PROGRESS_FRACTION("progress_fraction", 0xCC0D1017.toInt(), 0xFFFFFFFF.toInt(), 0xFF7C5CFF.toInt());

    companion object {
        fun fromStorageKey(key: String?): EpisodeBadgeTemplate =
            entries.firstOrNull { it.storageKey == key } ?: STUDIO_GRADIENT
    }
}

enum class EpisodeBadgePosition(val storageKey: String) {
    TOP_LEFT("tl"),
    TOP_RIGHT("tr"),
    CENTER("c"),
    BOTTOM_LEFT("bl"),
    BOTTOM_RIGHT("br");

    companion object {
        fun fromStorageKey(key: String?): EpisodeBadgePosition =
            entries.firstOrNull { it.storageKey == key } ?: TOP_LEFT
    }
}

enum class EpisodeBadgeSize(val storageKey: String, val scaleFactor: Float) {
    SMALL("sm", 0.78f),
    MEDIUM("md", 1.0f),
    LARGE("lg", 1.28f);

    companion object {
        fun fromStorageKey(key: String?): EpisodeBadgeSize =
            entries.firstOrNull { it.storageKey == key } ?: MEDIUM
    }
}

enum class EpisodeBadgeFormat(val storageKey: String, val sampleLabel: String) {
    TAP_NUM("tap", "Tập 1"),
    TAP_PADDED("tap_pad", "Tập 01"),
    PART_NUM("part", "PART 1"),
    PART_PADDED("part_pad", "PART 01"),
    EP_NUM("ep", "EP 1"),
    HASH_NUM("hash", "#01"),
    FRACTION("fraction", "01 / 08"),
    CUSTOM("custom", "Tự nhập");

    companion object {
        fun fromStorageKey(key: String?): EpisodeBadgeFormat =
            entries.firstOrNull { it.storageKey == key } ?: TAP_PADDED
    }
}

data class EpisodeBadgeLabel(
    val primaryText: String,
    val secondaryText: String = "",
    val progressRatio: Float = 0f
)

data class EpisodeBadgeConfig(
    val enabled: Boolean = false,
    val template: EpisodeBadgeTemplate = EpisodeBadgeTemplate.STUDIO_GRADIENT,
    val position: EpisodeBadgePosition = EpisodeBadgePosition.TOP_LEFT,
    val size: EpisodeBadgeSize = EpisodeBadgeSize.MEDIUM,
    val format: EpisodeBadgeFormat = EpisodeBadgeFormat.TAP_PADDED,
    val customPrefix: String = "Tập",
    val startNumber: Int = 1,
    val bgColorArgb: Int? = null,
    val textColorArgb: Int? = null,
    val saveSeparateJpg: Boolean = false,
    val burnIntoIntroFrame: Boolean = true
) {
    val resolvedBgArgb: Int get() = bgColorArgb ?: template.defaultBgArgb
    val resolvedTextArgb: Int get() = textColorArgb ?: template.defaultTextArgb

    fun resolveLabel(segmentIndexOneBased: Int, totalSegments: Int): EpisodeBadgeLabel {
        val safeTotal = totalSegments.coerceAtLeast(1)
        val safeIndex = segmentIndexOneBased.coerceAtLeast(1)
        val displayNumber = startNumber.coerceAtLeast(0) + (safeIndex - 1)
        val padded = displayNumber.toString().padStart(2, '0')
        val totalPadded = (startNumber.coerceAtLeast(0) + safeTotal - 1).toString().padStart(2, '0')
        val ratio = (safeIndex.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)

        val (prefix, main) = when (format) {
            EpisodeBadgeFormat.TAP_NUM -> "TẬP" to "Tập $displayNumber"
            EpisodeBadgeFormat.TAP_PADDED -> "TẬP" to "Tập $padded"
            EpisodeBadgeFormat.PART_NUM -> "PART" to "PART $displayNumber"
            EpisodeBadgeFormat.PART_PADDED -> "PART" to "PART $padded"
            EpisodeBadgeFormat.EP_NUM -> "EP" to "EP $displayNumber"
            EpisodeBadgeFormat.HASH_NUM -> "#" to "#$padded"
            EpisodeBadgeFormat.FRACTION -> "TẬP" to "$padded / $totalPadded"
            EpisodeBadgeFormat.CUSTOM -> {
                val clean = customPrefix.trim().ifEmpty { "Tập" }
                clean.uppercase() to "$clean $padded"
            }
        }

        return when (template) {
            EpisodeBadgeTemplate.BIG_POSTER -> EpisodeBadgeLabel(
                primaryText = if (format == EpisodeBadgeFormat.FRACTION) "$padded/$totalPadded" else padded,
                secondaryText = prefix,
                progressRatio = ratio
            )
            EpisodeBadgeTemplate.PROGRESS_FRACTION -> EpisodeBadgeLabel(
                primaryText = main,
                secondaryText = "$safeIndex/$safeTotal",
                progressRatio = ratio
            )
            else -> EpisodeBadgeLabel(
                primaryText = main,
                secondaryText = "",
                progressRatio = ratio
            )
        }
    }
}

data class EpisodeBadgeJobSpec(
    val config: EpisodeBadgeConfig,
    val segmentIndex: Int,
    val totalSegments: Int
) {
    fun resolveLabel(): EpisodeBadgeLabel = config.resolveLabel(segmentIndex, totalSegments)
}

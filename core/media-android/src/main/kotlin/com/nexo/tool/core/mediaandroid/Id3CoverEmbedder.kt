package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.net.Uri

/**
 * Loads validated cover art bytes from ContentResolver so ID3v2.3 + APIC frame serialization
 * runs strictly inside NexoCoreEngine (C++17 container_metadata.cpp via JNI when loaded).
 */
internal object Id3CoverEmbedder {

    private const val MAX_COVER_BYTES = 8 * 1024 * 1024 // 8 MB safety guard

    data class CoverArtPayload(
        val mimeType: String,
        val bytes: ByteArray
    )

    fun loadCoverArt(context: Context, coverUriString: String?): CoverArtPayload? {
        if (coverUriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(coverUriString) }.getOrNull() ?: return null
        val imageBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES } ?: return null

        val mime = runCatching {
            context.contentResolver.getType(uri)
        }.getOrNull()?.takeIf { it.startsWith("image/") } ?: "image/jpeg"

        return CoverArtPayload(mimeType = mime, bytes = imageBytes)
    }
}

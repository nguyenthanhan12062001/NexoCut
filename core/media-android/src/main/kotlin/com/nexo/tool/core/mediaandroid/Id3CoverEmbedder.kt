package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

/**
 * Loads validated cover art bytes/bitmaps from ContentResolver or cached file:// URIs
 * so ID3v2.3 (`APIC`) and MP4 (`covr`) serialization run inside NexoCoreEngine.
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
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                java.io.File(uri.path!!).takeIf { it.isFile }?.readBytes()
            } else {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES } ?: return null

        val isPngHeader = imageBytes.size >= 4 &&
            imageBytes[0] == 0x89.toByte() &&
            imageBytes[1] == 'P'.code.toByte() &&
            imageBytes[2] == 'N'.code.toByte() &&
            imageBytes[3] == 'G'.code.toByte()

        val mime = when {
            isPngHeader -> "image/png"
            else -> runCatching {
                context.contentResolver.getType(uri)
            }.getOrNull()?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
        }

        return CoverArtPayload(mimeType = mime, bytes = imageBytes)
    }

    fun loadCoverBitmap(context: Context, coverUriString: String?): Bitmap? {
        val payload = loadCoverArt(context, coverUriString) ?: return null
        return runCatching {
            BitmapFactory.decodeByteArray(payload.bytes, 0, payload.bytes.size)
        }.getOrNull()
    }
}

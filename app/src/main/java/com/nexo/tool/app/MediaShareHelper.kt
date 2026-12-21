package com.nexo.tool.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.nexo.tool.core.ui.R
import java.io.File

internal fun shareExportedMedia(
    context: Context,
    outputPath: String,
    fileName: String
): Boolean {
    val uri = resolveShareUri(context, outputPath) ?: return false
    val mimeType = inferMediaMime(fileName)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_media_chooser_title)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

internal fun shareMultipleExportedMedia(
    context: Context,
    outputPaths: List<String>
): Boolean {
    val uris = ArrayList(outputPaths.mapNotNull { resolveShareUri(context, it) })
    if (uris.isEmpty()) return false
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "video/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_all_chooser_title)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

private fun resolveShareUri(context: Context, location: String): Uri? {
    if (location.startsWith("content://")) {
        return Uri.parse(location)
    }
    val file = if (location.startsWith("file://")) {
        Uri.parse(location).path?.let(::File)
    } else {
        File(location)
    } ?: return null
    if (!file.exists()) return null
    return runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

private fun inferMediaMime(fileName: String): String {
    val lower = fileName.lowercase()
    return when {
        lower.endsWith(".mp3") -> "audio/mpeg"
        lower.endsWith(".m4a") || lower.endsWith(".aac") -> "audio/mp4"
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
        lower.endsWith(".png") -> "image/png"
        else -> "video/mp4"
    }
}

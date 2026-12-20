package com.nexo.tool.feature.exportqueue.impl.components

import androidx.compose.runtime.Composable
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.ui.components.MediaOutputPreviewDialog

@Composable
internal fun OutputPreviewDialog(
    job: ExportJob,
    onDismiss: () -> Unit,
    onShare: ((outputPath: String, fileName: String) -> Unit)? = null
) {
    val path = job.outputPath ?: return
    val isVideo = job.mediaType == ExportMediaType.VIDEO_PART ||
        job.mediaType == ExportMediaType.COMPRESS_VIDEO ||
        (job.mediaType == ExportMediaType.MERGE_MEDIA && job.fileName.lowercase().endsWith(".mp4"))
    MediaOutputPreviewDialog(
        fileName = job.fileName,
        filePath = path,
        isVideo = isVideo,
        onDismiss = onDismiss,
        onShare = if (onShare != null) {
            { onShare(path, job.fileName) }
        } else null
    )
}

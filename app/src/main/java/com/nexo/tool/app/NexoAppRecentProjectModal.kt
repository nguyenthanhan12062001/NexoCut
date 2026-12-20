package com.nexo.tool.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.RecentProject
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.MediaOutputPreviewDialog

@Composable
internal fun RecentProjectModals(
    actionProject: RecentProject?,
    previewProject: RecentProject?,
    onDismissAction: () -> Unit,
    onDismissPreview: () -> Unit,
    onPlayOutput: (RecentProject) -> Unit,
    onShareOutput: (outputPath: String, fileName: String) -> Unit,
    onOpenInEditor: (RecentProject) -> Unit
) {
    actionProject?.let { project ->
        val outPath = project.outputPath
        AlertDialog(
            onDismissRequest = onDismissAction,
            modifier = Modifier.testTag("recent_project_action_dialog"),
            title = {
                Column {
                    Text(
                        text = project.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = project.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!outPath.isNullOrBlank()) {
                        Button(
                            onClick = { onPlayOutput(project) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("recent_action_play")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.queue_play_output))
                        }
                        OutlinedButton(
                            onClick = {
                                onDismissAction()
                                onShareOutput(outPath, project.fileName)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("recent_action_share")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_share))
                        }
                    }
                    OutlinedButton(
                        onClick = { onOpenInEditor(project) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("recent_action_reopen")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.studio_recent_open_editor))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissAction) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    previewProject?.let { project ->
        val outPath = project.outputPath
        if (!outPath.isNullOrBlank()) {
            MediaOutputPreviewDialog(
                fileName = project.fileName,
                filePath = outPath,
                isVideo = !project.isAudio,
                onDismiss = onDismissPreview,
                onShare = { onShareOutput(outPath, project.fileName) }
            )
        }
    }
}

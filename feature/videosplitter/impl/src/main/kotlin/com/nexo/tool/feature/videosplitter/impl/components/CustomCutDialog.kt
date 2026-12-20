package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.ui.R

@Composable
internal fun CustomCutEditorDialog(
    initialSeconds: Int,
    maxDurationMs: Long,
    customCutPointsMs: List<Long>,
    onAddCut: (Long) -> Unit,
    onRemoveCut: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var secondsInput by remember { mutableStateOf(initialSeconds.coerceAtLeast(1).toString()) }
    val maxSec = (maxDurationMs / 1_000L).coerceAtLeast(2L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.splitter_custom_cut_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = secondsInput,
                        onValueChange = { secondsInput = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.splitter_custom_cut_input_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_cut_seconds_input")
                    )
                    Button(
                        onClick = {
                            val sec = secondsInput.toLongOrNull() ?: return@Button
                            if (sec in 1L until maxSec) {
                                onAddCut(sec * 1_000L)
                            }
                        },
                        enabled = secondsInput.toLongOrNull()?.let { it in 1L until maxSec } == true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("custom_cut_add_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    }
                }

                Text(
                    text = stringResource(R.string.splitter_custom_cut_existing),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (customCutPointsMs.isEmpty()) {
                    Text(
                        text = stringResource(R.string.splitter_custom_cut_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        customCutPointsMs.forEach { cutMs ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = TimeFormatter.formatMmSs(cutMs),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    IconButton(onClick = { onRemoveCut(cutMs) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.action_cancel),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

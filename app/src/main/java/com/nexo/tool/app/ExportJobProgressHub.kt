package com.nexo.tool.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ExportNotificationSnapshot(
    val fileName: String,
    val progressPercent: Int,
    val activeCount: Int
)

/**
 * Process-scoped progress hub decoupling MediaExportForegroundService notification updates
 * from Compose DisposableEffect lifecycle so background exports keep reporting accurately.
 */
internal object ExportJobProgressHub {
    private val _snapshot = MutableStateFlow<ExportNotificationSnapshot?>(null)
    val snapshot: StateFlow<ExportNotificationSnapshot?> = _snapshot.asStateFlow()

    fun publish(fileName: String, progressPercent: Int, activeCount: Int) {
        _snapshot.value = ExportNotificationSnapshot(
            fileName = fileName,
            progressPercent = progressPercent.coerceIn(0, 100),
            activeCount = activeCount.coerceAtLeast(1)
        )
    }

    fun clear() {
        _snapshot.value = null
    }
}

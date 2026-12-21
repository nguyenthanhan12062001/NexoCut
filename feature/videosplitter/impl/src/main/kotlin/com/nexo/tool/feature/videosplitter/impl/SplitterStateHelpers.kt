package com.nexo.tool.feature.videosplitter.impl

import com.nexo.tool.core.model.CoverRef

/**
 * Manages undo/redo history for custom split cut points (pure Kotlin, zero android.* imports).
 */
internal class CutHistoryStack(private val maxEntries: Int = 30) {
    private val undoStack = ArrayDeque<List<Long>>()
    private val redoStack = ArrayDeque<List<Long>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun pushSnapshot(previousCuts: List<Long>) {
        undoStack.addLast(previousCuts.toList())
        while (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(currentCuts: List<Long>): List<Long>? {
        val prev = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(currentCuts.toList())
        return prev
    }

    fun redo(currentCuts: List<Long>): List<Long>? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(currentCuts.toList())
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

/**
 * Anchors custom segment cover images by core start time (with closest-match tolerance)
 * so adding or removing cut points preserves each cover on the right segment instead of shifting by index.
 */
internal class TimeAnchoredCoverStore {
    private val customByAnchorMs = mutableMapOf<Long, CoverRef>()
    private val autoThumbByStartMs = mutableMapOf<Long, CoverRef>()
    var batchCover: CoverRef? = null
        private set

    fun setCustomCover(coreStartMs: Long, cover: CoverRef) {
        customByAnchorMs[coreStartMs] = cover.copy(isCustomCover = true)
    }

    fun setBatchCover(cover: CoverRef) {
        batchCover = cover.copy(isCustomCover = true)
    }

    fun hasCustomCoverAt(coreStartMs: Long): Boolean = customByAnchorMs.containsKey(coreStartMs)

    fun setAutoThumb(coreStartMs: Long, cover: CoverRef) {
        if (!hasCustomCoverAt(coreStartMs) && batchCover == null) {
            autoThumbByStartMs[coreStartMs] = cover.copy(isCustomCover = false)
        }
    }

    fun resolveCover(coreStartMs: Long, coreEndMs: Long): CoverRef? {
        customByAnchorMs[coreStartMs]?.let { return it }
        val inRangeCustom = customByAnchorMs.entries.firstOrNull { (anchor, _) ->
            anchor in coreStartMs until coreEndMs
        }?.value
        if (inRangeCustom != null) return inRangeCustom
        batchCover?.let { return it }
        return autoThumbByStartMs[coreStartMs]
    }

    fun hasFreshAutoThumb(coreStartMs: Long): Boolean =
        autoThumbByStartMs[coreStartMs]?.hasImage == true

    fun clearCustomCovers() {
        customByAnchorMs.clear()
        batchCover = null
    }

    fun clear() {
        customByAnchorMs.clear()
        autoThumbByStartMs.clear()
        batchCover = null
    }
}

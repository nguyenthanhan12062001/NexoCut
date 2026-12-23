package com.nexo.tool.app

import android.content.Context
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.EpisodeBadgeFormat
import com.nexo.tool.core.model.EpisodeBadgeJobSpec
import com.nexo.tool.core.model.EpisodeBadgePosition
import com.nexo.tool.core.model.EpisodeBadgeSize
import com.nexo.tool.core.model.EpisodeBadgeTemplate
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.model.VideoCoverEmbedMode
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight SharedPreferences snapshot store for ExportQueue jobs so simple video-split
 * and completed job records survive app process restarts.
 */
internal class ExportQueueStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(jobs: List<ExportJob>) {
        val trimmed = jobs.take(MAX_PERSISTED_JOBS)
        val array = JSONArray()
        trimmed.forEach { job ->
            array.put(
                JSONObject().apply {
                    put("id", job.id)
                    put("fileName", job.fileName)
                    put("pairedCoverName", job.pairedCoverName.orEmpty())
                    put("mediaType", job.mediaType.name)
                    put("status", job.status.name)
                    put("progressPercent", job.progressPercent)
                    put("coverUri", job.cover.uriString.orEmpty())
                    put("coverCustom", job.cover.isCustomCover)
                    put("sourceUri", job.sourceUriString.orEmpty())
                    put("exportStartMs", job.exportStartMs)
                    put("exportEndMs", job.exportEndMs)
                    put("outputPath", job.outputPath.orEmpty())
                    put("errorMessage", job.errorMessage.orEmpty())
                    put("frameAccurate", job.frameAccurate)
                    put("fadeOutToBlackMs", job.fadeOutToBlackMs)
                    put("embedMode", job.videoCoverEmbedMode.storageKey)
                    job.episodeBadge?.let { badge ->
                        put("episodeBadge", JSONObject().apply {
                            put("enabled", badge.config.enabled)
                            put("template", badge.config.template.storageKey)
                            put("position", badge.config.position.storageKey)
                            put("size", badge.config.size.storageKey)
                            put("format", badge.config.format.storageKey)
                            put("customPrefix", badge.config.customPrefix)
                            put("startNumber", badge.config.startNumber)
                            badge.config.bgColorArgb?.let { put("bgColor", it) }
                            badge.config.textColorArgb?.let { put("textColor", it) }
                            put("saveJpg", badge.config.saveSeparateJpg)
                            put("burnIntro", badge.config.burnIntoIntroFrame)
                            put("segIndex", badge.segmentIndex)
                            put("totalSegs", badge.totalSegments)
                        })
                    }
                }
            )
        }
        prefs.edit().putString(KEY_QUEUE_JSON, array.toString()).apply()
    }

    fun restore(): List<ExportJob> {
        val raw = prefs.getString(KEY_QUEUE_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val mediaType = runCatching {
                        ExportMediaType.valueOf(obj.getString("mediaType"))
                    }.getOrNull() ?: continue
                    val status = runCatching {
                        ExportJobStatus.valueOf(obj.getString("status"))
                    }.getOrDefault(ExportJobStatus.FAILED)
                    // Only restore video-part jobs as re-runnable and any completed/failed/cancelled records
                    val isReRunnable = mediaType == ExportMediaType.VIDEO_PART &&
                        (status == ExportJobStatus.QUEUED || status == ExportJobStatus.RUNNING)
                    val isTerminal = status == ExportJobStatus.COMPLETED ||
                        status == ExportJobStatus.FAILED ||
                        status == ExportJobStatus.CANCELLED
                    if (!isReRunnable && !isTerminal) continue

                    val coverUri = obj.optString("coverUri").takeIf { it.isNotBlank() }
                    add(
                        ExportJob(
                            id = obj.getString("id"),
                            fileName = obj.getString("fileName"),
                            pairedCoverName = obj.optString("pairedCoverName").takeIf { it.isNotBlank() },
                            mediaType = mediaType,
                            status = if (status == ExportJobStatus.RUNNING) ExportJobStatus.QUEUED else status,
                            progressPercent = if (status == ExportJobStatus.RUNNING) 0 else obj.optInt("progressPercent", 0),
                            cover = if (coverUri != null) {
                                CoverRef(CoverSourceKind.URI, coverUri, obj.optBoolean("coverCustom", false))
                            } else CoverRef(),
                            sourceUriString = obj.optString("sourceUri").takeIf { it.isNotBlank() },
                            exportStartMs = obj.optLong("exportStartMs", 0L),
                            exportEndMs = obj.optLong("exportEndMs", 0L),
                            outputPath = obj.optString("outputPath").takeIf { it.isNotBlank() },
                            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
                            frameAccurate = obj.optBoolean("frameAccurate", false),
                            fadeOutToBlackMs = obj.optLong("fadeOutToBlackMs", 0L).coerceAtLeast(0L),
                            videoCoverEmbedMode = VideoCoverEmbedMode.fromStorageKey(obj.optString("embedMode")),
                            episodeBadge = obj.optJSONObject("episodeBadge")?.let { b ->
                                EpisodeBadgeJobSpec(
                                    config = EpisodeBadgeConfig(
                                        enabled = b.optBoolean("enabled", false),
                                        template = EpisodeBadgeTemplate.fromStorageKey(b.optString("template")),
                                        position = EpisodeBadgePosition.fromStorageKey(b.optString("position")),
                                        size = EpisodeBadgeSize.fromStorageKey(b.optString("size")),
                                        format = EpisodeBadgeFormat.fromStorageKey(b.optString("format")),
                                        customPrefix = b.optString("customPrefix", "Tập"),
                                        startNumber = b.optInt("startNumber", 1).coerceAtLeast(0),
                                        bgColorArgb = if (b.has("bgColor")) b.optInt("bgColor") else null,
                                        textColorArgb = if (b.has("textColor")) b.optInt("textColor") else null,
                                        saveSeparateJpg = b.optBoolean("saveJpg", false),
                                        burnIntoIntroFrame = b.optBoolean("burnIntro", true)
                                    ),
                                    segmentIndex = b.optInt("segIndex", 1).coerceAtLeast(1),
                                    totalSegments = b.optInt("totalSegs", 1).coerceAtLeast(1)
                                )
                            }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "nexocut_export_queue"
        const val KEY_QUEUE_JSON = "queue_jobs_json"
        const val MAX_PERSISTED_JOBS = 60
    }
}

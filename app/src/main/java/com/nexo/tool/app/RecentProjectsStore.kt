package com.nexo.tool.app

import android.content.Context
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.RecentProject
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight local persistence for real exported projects shown on StudioScreen.
 * Supports up to 50 entries and per-item deletion.
 */
internal class RecentProjectsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readAll(): List<RecentProject> {
        val raw = prefs.getString(KEY_RECENT_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uri = obj.optString("sourceUri").takeIf { it.isNotBlank() }
                    val coverUri = obj.optString("coverUri").takeIf { it.isNotBlank() }
                    val outPath = obj.optString("outputPath").takeIf { it.isNotBlank() }
                    add(
                        RecentProject(
                            id = obj.getString("id"),
                            fileName = obj.getString("fileName"),
                            subtitle = obj.optString("subtitle"),
                            isAudio = obj.optBoolean("isAudio", false),
                            cover = if (coverUri != null) CoverRef(CoverSourceKind.URI, coverUri) else CoverRef(),
                            sourceUriString = uri,
                            outputPath = outPath,
                            timestampMs = obj.optLong("timestampMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun record(project: RecentProject): List<RecentProject> {
        val updated = (listOf(project) + readAll().filterNot {
            it.sourceUriString != null && it.sourceUriString == project.sourceUriString && it.fileName == project.fileName
        }).take(MAX_ITEMS)
        persist(updated)
        return updated
    }

    fun deleteById(projectId: String): List<RecentProject> {
        val updated = readAll().filterNot { it.id == projectId }
        persist(updated)
        return updated
    }

    fun clear() {
        prefs.edit().remove(KEY_RECENT_JSON).apply()
    }

    private fun persist(items: List<RecentProject>) {
        val array = JSONArray()
        items.forEach { p ->
            array.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("fileName", p.fileName)
                    put("subtitle", p.subtitle)
                    put("isAudio", p.isAudio)
                    put("coverUri", p.cover.uriString.orEmpty())
                    put("sourceUri", p.sourceUriString.orEmpty())
                    put("outputPath", p.outputPath.orEmpty())
                    put("timestampMs", p.timestampMs)
                }
            )
        }
        prefs.edit().putString(KEY_RECENT_JSON, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "nexocut_recent_projects"
        const val KEY_RECENT_JSON = "recent_projects_json"
        const val MAX_ITEMS = 50
    }
}

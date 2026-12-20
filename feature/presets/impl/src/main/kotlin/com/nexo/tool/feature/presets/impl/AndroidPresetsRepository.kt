package com.nexo.tool.feature.presets.impl

import android.content.Context
import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.PresetIconKind
import com.nexo.tool.core.model.ToolPreset
import com.nexo.tool.feature.presets.api.PresetsRepository
import org.json.JSONArray
import org.json.JSONObject

class AndroidPresetsRepository(context: Context) : PresetsRepository {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readPresets(): List<ToolPreset> {
        val raw = prefs.getString(KEY_PRESETS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val category = runCatching { PresetCategory.valueOf(obj.getString("category")) }
                        .getOrDefault(PresetCategory.VIDEO)
                    val iconKind = runCatching { PresetIconKind.valueOf(obj.optString("iconKind")) }
                        .getOrDefault(
                            if (category == PresetCategory.VIDEO) PresetIconKind.VERTICAL_CLIP
                            else PresetIconKind.AUDIO_STUDIO
                        )
                    val formatName = obj.optString("audioFormat").takeIf { it.isNotBlank() }
                    val audioFormat = formatName?.let { name ->
                        AudioOutputFormat.entries.firstOrNull { it.name == name }
                    }
                    add(
                        ToolPreset(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            subtitle = obj.optString("subtitle"),
                            category = category,
                            iconKind = iconKind,
                            segmentDurationMs = if (obj.has("segmentDurationMs") && !obj.isNull("segmentDurationMs")) {
                                obj.getLong("segmentDurationMs")
                            } else null,
                            overlapMs = if (obj.has("overlapMs") && !obj.isNull("overlapMs")) {
                                obj.getLong("overlapMs")
                            } else null,
                            audioFormat = audioFormat
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    override fun savePresets(presets: List<ToolPreset>) {
        val array = JSONArray()
        presets.forEach { preset ->
            array.put(
                JSONObject().apply {
                    put("id", preset.id)
                    put("title", preset.title)
                    put("subtitle", preset.subtitle)
                    put("category", preset.category.name)
                    put("iconKind", preset.iconKind.name)
                    if (preset.segmentDurationMs != null) put("segmentDurationMs", preset.segmentDurationMs)
                    if (preset.overlapMs != null) put("overlapMs", preset.overlapMs)
                    if (preset.audioFormat != null) put("audioFormat", preset.audioFormat!!.name)
                }
            )
        }
        prefs.edit().putString(KEY_PRESETS_JSON, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "nexocut_presets"
        const val KEY_PRESETS_JSON = "presets_json"
    }
}

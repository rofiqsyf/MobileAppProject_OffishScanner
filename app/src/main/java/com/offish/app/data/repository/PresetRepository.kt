package com.offish.app.data.repository

import android.content.Context
import androidx.core.util.AtomicFile
import com.offish.app.domain.model.DenoiseLevel
import com.offish.app.domain.model.FilterPreset
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.UUID

class PresetRepository(private val context: Context) {

    private val presetFile = File(context.filesDir, "custom_presets.json")
    private val atomicFile = AtomicFile(presetFile)
    private val lock = Any()

    private val _presets = MutableStateFlow<List<FilterPreset>>(emptyList())
    val presets: StateFlow<List<FilterPreset>> = _presets.asStateFlow()

    init {
        loadPresets()
    }

    private fun loadPresets() {
        val list = mutableListOf<FilterPreset>()

        FilterType.entries.forEach { type ->
            list.add(
                FilterPreset(
                    id = "sys_${type.name}",
                    name = type.displayName,
                    settings = FilterSettings.defaultFor(type),
                    isCustom = false
                )
            )
        }

        val jsonText = try {
            String(atomicFile.readFully(), Charsets.UTF_8)
        } catch (_: FileNotFoundException) {
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

        if (!jsonText.isNullOrBlank()) {
            try {
                val json = JSONArray(jsonText)
                for (i in 0 until json.length()) {
                    try {
                        val obj = json.getJSONObject(i)
                        val filterTypeStr = obj.optString("filterType", FilterType.AUTO_ENHANCE.name)
                        val fType = try { FilterType.valueOf(filterTypeStr) } catch (_: Exception) { FilterType.AUTO_ENHANCE }
                        val denoiseStr = obj.optString("denoiseLevel", DenoiseLevel.OFF.name)
                        val dLevel = try { DenoiseLevel.valueOf(denoiseStr) } catch (_: Exception) { DenoiseLevel.OFF }

                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue

                        val settings = FilterSettings(
                            filterType = fType,
                            brightness = obj.optInt("brightness", 0).coerceIn(-100, 100),
                            contrast = obj.optInt("contrast", 0).coerceIn(-100, 100),
                            sharpness = obj.optInt("sharpness", 0).coerceIn(-100, 100),
                            bwThreshold = obj.optInt("bwThreshold", 128).coerceIn(0, 255),
                            denoiseLevel = dLevel,
                            saturation = obj.optInt("saturation", 0).coerceIn(-100, 100),
                            shadowRemoval = obj.optInt("shadowRemoval", 50).coerceIn(0, 100),
                            outputDpi = obj.optInt("outputDpi", 200).coerceIn(150, 300)
                        )

                        list.add(
                            FilterPreset(
                                id = id,
                                name = name,
                                settings = settings,
                                isCustom = true
                            )
                        )
                    } catch (entryEx: Exception) {
                        entryEx.printStackTrace()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        _presets.value = list
    }

    fun saveCustomPreset(name: String, settings: FilterSettings): Boolean = synchronized(lock) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return false
        val currentCustom = _presets.value.filter { it.isCustom }
        if (currentCustom.size >= 10) {
            return false
        }

        val newPreset = FilterPreset(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName.take(28),
            settings = settings,
            isCustom = true
        )

        val updated = _presets.value.toMutableList().apply { add(newPreset) }
        _presets.value = updated
        persistCustomPresetsLocked(updated)
        return true
    }

    fun deleteCustomPreset(id: String) = synchronized(lock) {
        val updated = _presets.value.filterNot { it.id == id && it.isCustom }
        _presets.value = updated
        persistCustomPresetsLocked(updated)
    }

    private fun persistCustomPresetsLocked(allPresets: List<FilterPreset>) {
        val customOnly = allPresets.filter { it.isCustom }
        val array = JSONArray()

        for (p in customOnly) {
            val obj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("filterType", p.settings.filterType.name)
                put("brightness", p.settings.brightness)
                put("contrast", p.settings.contrast)
                put("sharpness", p.settings.sharpness)
                put("bwThreshold", p.settings.bwThreshold)
                put("denoiseLevel", p.settings.denoiseLevel.name)
                put("saturation", p.settings.saturation)
                put("shadowRemoval", p.settings.shadowRemoval)
                put("outputDpi", p.settings.outputDpi)
            }
            array.put(obj)
        }

        var fos: FileOutputStream? = null
        try {
            fos = atomicFile.startWrite()
            fos.write(array.toString(2).toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(fos)
        } catch (e: Exception) {
            atomicFile.failWrite(fos)
            e.printStackTrace()
        }
    }
}

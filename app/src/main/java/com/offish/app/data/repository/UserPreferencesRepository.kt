package com.offish.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.offish.app.domain.model.FilterType
import com.offish.app.domain.model.PdfPageSize
import com.offish.app.domain.model.PdfQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

data class AppPreferences(
    val defaultFilter: FilterType = FilterType.AUTO_ENHANCE,
    val defaultDpi: Int = 300,
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val themeMode: String = "system", // "system", "light", "dark"
    val hybridServerEnabled: Boolean = true, // Auto-use Ultra-Accurate private server when URL configured; instant offline fallback otherwise
    val hybridServerUrl: String = "",
    val hybridServerToken: String = ""
) {
    fun toDefaultPdfQuality(): PdfQuality = when {
        defaultDpi <= 150 -> PdfQuality.SMALL
        defaultDpi <= 200 -> PdfQuality.MEDIUM
        else -> PdfQuality.HIGH
    }
}

class UserPreferencesRepository(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("offish_prefs", Context.MODE_PRIVATE)
    private val writeLock = Any()

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    private fun loadPreferences(): AppPreferences {
        val filterStr = prefs.getString("default_filter", FilterType.AUTO_ENHANCE.name) ?: FilterType.AUTO_ENHANCE.name
        val filterType = try { FilterType.valueOf(filterStr) } catch (_: Exception) { FilterType.AUTO_ENHANCE }

        val sizeStr = prefs.getString("default_page_size", PdfPageSize.A4.name) ?: PdfPageSize.A4.name
        val pageSize = try { PdfPageSize.valueOf(sizeStr) } catch (_: Exception) { PdfPageSize.A4 }

        val rawDpi = prefs.getInt("default_dpi", 300).coerceIn(150, 300)
        val rawTheme = prefs.getString("theme_mode", "system") ?: "system"
        val validTheme = if (rawTheme in listOf("system", "light", "dark")) rawTheme else "system"
        val hybridEnabled = prefs.getBoolean("hybrid_server_enabled", true)
        val hybridUrl = prefs.getString("hybrid_server_url", "") ?: ""
        val hybridToken = prefs.getString("hybrid_server_token", "") ?: ""

        return AppPreferences(
            defaultFilter = filterType,
            defaultDpi = rawDpi,
            defaultPageSize = pageSize,
            themeMode = validTheme,
            hybridServerEnabled = hybridEnabled,
            hybridServerUrl = hybridUrl,
            hybridServerToken = hybridToken
        )
    }

    fun updatePreferences(update: (AppPreferences) -> AppPreferences) {
        synchronized(writeLock) {
            val newPrefs = _preferences.updateAndGet { current ->
                val next = update(current)
                next.copy(defaultDpi = next.defaultDpi.coerceIn(150, 300))
            }
            prefs.edit().apply {
                putString("default_filter", newPrefs.defaultFilter.name)
                putInt("default_dpi", newPrefs.defaultDpi)
                putString("default_page_size", newPrefs.defaultPageSize.name)
                putString("theme_mode", newPrefs.themeMode)
                putBoolean("hybrid_server_enabled", newPrefs.hybridServerEnabled)
                putString("hybrid_server_url", newPrefs.hybridServerUrl.trim())
                putString("hybrid_server_token", newPrefs.hybridServerToken.trim())
                apply()
            }
        }
    }
}

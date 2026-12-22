package com.smartwarehouse.scanner.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class AppFeatureConfig(
    val id: String,
    val defaultName: String,
    val isWorkFeature: Boolean,
    val defaultEnabled: Boolean = true
)

data class AppFeatureSettings(
    val enabledMap: Map<String, Boolean> = emptyMap(),
    val nameMap: Map<String, String> = emptyMap()
) {
    fun isEnabled(id: String): Boolean {
        val def = AppFeatureSettingsStore.ALL_FEATURES.firstOrNull { it.id == id }?.defaultEnabled ?: true
        return enabledMap[id] ?: def
    }

    fun labelOf(id: String): String {
        val custom = nameMap[id]?.trim().orEmpty()
        if (custom.isNotEmpty()) return custom
        return AppFeatureSettingsStore.ALL_FEATURES.firstOrNull { it.id == id }?.defaultName ?: id
    }

    fun isAnyWorkEnabled(): Boolean =
        AppFeatureSettingsStore.ALL_FEATURES.filter { it.isWorkFeature }.any { isEnabled(it.id) }
}

object AppFeatureSettingsStore {
    const val F_FIND = "find_material"
    const val F_SHIP32 = "ship32"
    const val F_SIGN = "container_sign"
    const val F_MATLIB = "mat_lib"
    const val F_EXCEL = "excel_lookup"
    const val F_HISTORY = "history"
    const val F_CATALOG = "catalog_32da"

    const val F_GRAB_TIKTOK = "grab_tiktok"
    const val F_PLANNER = "clean_planner"
    const val F_DISCIPLINE = "discipline"
    const val F_EXPENSE = "expense"
    const val F_DIARY = "diary"
    const val F_MOVIES = "movies"
    const val F_SALARY = "salary"
    const val F_BACKUP = "backup"

    val ALL_FEATURES = listOf(
        // Tính năng Công ty / Kho
        AppFeatureConfig(F_FIND, "Tìm liệu", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_SHIP32, "Gửi 32", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_SIGN, "Ký công", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_MATLIB, "TT Liệu", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_EXCEL, "Excel", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_HISTORY, "Lịch sử", isWorkFeature = true, defaultEnabled = true),
        AppFeatureConfig(F_CATALOG, "32/ĐA", isWorkFeature = true, defaultEnabled = true),
        // Tính năng Cá nhân
        AppFeatureConfig(F_GRAB_TIKTOK, "Grab • TikTok", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_PLANNER, "Kế hoạch", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_DISCIPLINE, "Kỷ luật cũ (Marvel)", isWorkFeature = false, defaultEnabled = false),
        AppFeatureConfig(F_EXPENSE, "Chi tiêu", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_DIARY, "Nhật ký", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_MOVIES, "Phim Offline", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_SALARY, "Tính lương", isWorkFeature = false, defaultEnabled = true),
        AppFeatureConfig(F_BACKUP, "Sao lưu ZIP", isWorkFeature = false, defaultEnabled = true)
    )

    private const val PREF_NAME = "app_feature_settings_prefs"
    private const val KEY_JSON = "settings_json_v1"

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun load(ctx: Context): AppFeatureSettings = runCatching {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_JSON, "").orEmpty()
        if (raw.isBlank()) return AppFeatureSettings()
        val obj = JSONObject(raw)
        val enObj = obj.optJSONObject("enabled") ?: JSONObject()
        val nmObj = obj.optJSONObject("names") ?: JSONObject()
        val enMap = mutableMapOf<String, Boolean>()
        val nmMap = mutableMapOf<String, String>()
        ALL_FEATURES.forEach { f ->
            if (enObj.has(f.id)) enMap[f.id] = enObj.optBoolean(f.id, f.defaultEnabled)
            if (nmObj.has(f.id)) nmMap[f.id] = nmObj.optString(f.id, "")
        }
        AppFeatureSettings(enMap, nmMap)
    }.getOrDefault(AppFeatureSettings())

    fun save(ctx: Context, settings: AppFeatureSettings) {
        val enObj = JSONObject()
        val nmObj = JSONObject()
        settings.enabledMap.forEach { (k, v) -> enObj.put(k, v) }
        settings.nameMap.forEach { (k, v) -> if (v.isNotBlank()) nmObj.put(k, v.trim()) }
        val root = JSONObject().put("enabled", enObj).put("names", nmObj)
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, root.toString())
            .apply()
        _version.value = _version.value + 1
    }

    fun resetDefaults(ctx: Context) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().remove(KEY_JSON).apply()
        _version.value = _version.value + 1
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}

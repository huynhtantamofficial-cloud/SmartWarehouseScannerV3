package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class PersonalBackupStats(
    val filesCount: Int,
    val publicPath: String,
    val cacheFile: File,
    val sizeBytes: Long
)

object PersonalBackupManager {
    const val PUBLIC_BACKUP_FOLDER = "SmartWarehouseBackup"

    private val CORE_FILES = listOf(
        "grab_tiktok_db.json",
        "grab_gps_tracks.json",
        "grab_fuel_logs.json",
        "clean_planner_db.json",
        "daily_discipline_db.json",
        "discipline_custom_tasks.json",
        "discipline_custom_templates.json",
        "minh_progress_v1.json",
        "personal_expense_v1.json",
        "daily_diary_db.json"
    )

    private val PREF_NAMES = listOf(
        "app_feature_settings_prefs",
        "personal_expense_prefs",
        "daily_diary_prefs",
        GrabTikTokStore.PREF_NAME,
        DisciplineReminderManager.PREF_NAME
    )

    private fun exportPrefsToJson(ctx: Context, prefName: String): String {
        val map = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE).all
        val root = JSONObject()
        map.forEach { (k, v) ->
            when (v) {
                is String -> root.put(k, JSONObject().put("t", "S").put("v", v))
                is Boolean -> root.put(k, JSONObject().put("t", "B").put("v", v))
                is Int -> root.put(k, JSONObject().put("t", "I").put("v", v))
                is Long -> root.put(k, JSONObject().put("t", "L").put("v", v))
                is Float -> root.put(k, JSONObject().put("t", "F").put("v", v.toDouble()))
                is Set<*> -> {
                    val arr = JSONArray()
                    v.forEach { item -> if (item is String) arr.put(item) }
                    root.put(k, JSONObject().put("t", "SS").put("v", arr))
                }
            }
        }
        return root.toString()
    }

    private fun importPrefsFromJson(ctx: Context, prefName: String, jsonText: String) {
        val root = JSONObject(jsonText)
        val ed = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val entry = root.optJSONObject(k) ?: continue
            when (entry.optString("t")) {
                "S" -> ed.putString(k, entry.optString("v", ""))
                "B" -> ed.putBoolean(k, entry.optBoolean("v", false))
                "I" -> ed.putInt(k, entry.optInt("v", 0))
                "L" -> ed.putLong(k, entry.optLong("v", 0L))
                "F" -> ed.putFloat(k, entry.optDouble("v", 0.0).toFloat())
                "SS" -> {
                    val arr = entry.optJSONArray("v") ?: JSONArray()
                    val set = (0 until arr.length()).mapNotNull { arr.optString(it) }.toSet()
                    ed.putStringSet(k, set)
                }
            }
        }
        ed.apply()
    }

    fun exportPersonalZip(ctx: Context, includeDiaryPhotos: Boolean = true): Result<PersonalBackupStats> = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val fileName = "PersonalBackup_$stamp.zip"
        val cacheDir = File(ctx.cacheDir, "personal_backups").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)

        var fileCount = 0
        ZipOutputStream(FileOutputStream(cacheFile)).use { zos ->
            fun putFile(entryPath: String, f: File) {
                if (!f.exists() || !f.isFile) return
                zos.putNextEntry(ZipEntry(entryPath))
                f.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
                fileCount++
            }

            fun putDir(prefix: String, dir: File) {
                if (!dir.exists() || !dir.isDirectory) return
                dir.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.forEach { f ->
                    val rel = f.relativeTo(dir).path.replace("\\", "/")
                    putFile("$prefix/$rel", f)
                }
            }

            // 1. Core JSON databases
            CORE_FILES.forEach { nm ->
                putFile("files/$nm", File(ctx.filesDir, nm))
            }

            // 2. Marvel Avatars
            putDir("files/marvel_avatars", File(ctx.filesDir, "marvel_avatars"))

            // 3. Optional Diary Photos
            if (includeDiaryPhotos) {
                putDir("files/daily_diary_photos", File(ctx.filesDir, "daily_diary_photos"))
                putDir("files/grab_tiktok_photos", File(ctx.filesDir, "grab_tiktok_photos"))
            }

            // 4. SharedPreferences exported cleanly as JSON
            PREF_NAMES.forEach { pn ->
                val json = exportPrefsToJson(ctx, pn)
                zos.putNextEntry(ZipEntry("prefs/$pn.json"))
                zos.write(json.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                fileCount++
            }
        }

        // Copy to public Download/SmartWarehouseBackup/
        val publicPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_BACKUP_FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file ZIP trong Download")
            r.openOutputStream(uri)?.use { out -> cacheFile.inputStream().use { it.copyTo(out) } }
            cv.clear()
            cv.put(MediaStore.Downloads.IS_PENDING, 0)
            r.update(uri, cv, null, null)
            "Download/$PUBLIC_BACKUP_FOLDER/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                PUBLIC_BACKUP_FOLDER
            ).apply { mkdirs() }
            val out = File(dir, fileName)
            cacheFile.copyTo(out, overwrite = true)
            out.absolutePath
        }

        PersonalBackupStats(
            filesCount = fileCount,
            publicPath = publicPath,
            cacheFile = cacheFile,
            sizeBytes = cacheFile.length()
        )
    }

    fun restorePersonalZip(ctx: Context, zipUri: Uri): Result<Int> = runCatching {
        var restoredCount = 0
        val canonicalRoot = ctx.filesDir.canonicalFile
        ctx.contentResolver.openInputStream(zipUri)?.use { ins ->
            ZipInputStream(ins).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace("\\", "/")
                    if (!entry.isDirectory && !name.contains("..")) {
                        when {
                            name.startsWith("files/") -> {
                                val rel = name.removePrefix("files/")
                                val target = File(ctx.filesDir, rel).canonicalFile
                                if (target.path.startsWith(canonicalRoot.path)) {
                                    target.parentFile?.mkdirs()
                                    FileOutputStream(target).use { fos -> zis.copyTo(fos) }
                                    restoredCount++
                                }
                            }
                            name.startsWith("prefs/") && name.endsWith(".json") -> {
                                val prefName = name.removePrefix("prefs/").removeSuffix(".json")
                                if (prefName in PREF_NAMES) {
                                    val txt = zis.readBytes().toString(Charsets.UTF_8)
                                    importPrefsFromJson(ctx, prefName, txt)
                                    restoredCount++
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        }
        // Làm mới tức thời toàn bộ giao diện & hẹn lại thông báo
        GrabTikTokStore.bumpVersion()
        GrabGpsFuelStore.bumpVersion()
        CleanTaskPlannerStore.bumpVersion()
        DailyDisciplineStore.bumpVersion()
        MinhProgressStore.bumpVersion()
        PersonalExpenseStore.bumpVersion()
        DailyDiaryStore.bumpVersion()
        AppFeatureSettingsStore.bumpVersion()
        DisciplineReminderManager.rescheduleAll(ctx)
        restoredCount
    }

    fun shareBackupZip(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Gửi file Sao lưu ZIP: ${file.name}"))
    }
}

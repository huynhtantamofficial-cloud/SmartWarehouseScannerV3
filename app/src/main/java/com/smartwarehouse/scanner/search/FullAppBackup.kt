package com.smartwarehouse.scanner.search

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

object FullAppBackup {
    private const val PREFIX = "SmartWarehouse_FULL_"

    private fun zipDir(root: File, folderName: String, zos: ZipOutputStream) {
        if (!root.exists()) return
        root.walkTopDown().forEach { f ->
            if (!f.isFile) return@forEach
if (folderName == "files" && f.name.startsWith(PREFIX) && f.name.endsWith(".zip")) return@forEach
            val rel = f.relativeTo(root).path.replace('\\', '/')
            if (folderName == "files" && (rel == "offline_movies" || rel.startsWith("offline_movies/"))) return@forEach
            zos.putNextEntry(ZipEntry("$folderName/$rel"))
            FileInputStream(f).use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }

    fun exportFullZip(ctx: Context): Result<File> = runCatching {
        ctx.filesDir.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".zip") }?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        val out = File(ctx.filesDir, "${PREFIX}${stamp}.zip")
        val dataDir = File(ctx.applicationInfo.dataDir)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            zipDir(ctx.filesDir, "files", zos)
            zipDir(File(dataDir, "shared_prefs"), "shared_prefs", zos)
            zipDir(File(dataDir, "databases"), "databases", zos)
        }
        out
    }

    fun exportAndUploadToTelegram(ctx: Context): Result<File> = runCatching {
        require(CloudVaultManager.isConfigured(ctx)) { "Chưa cấu hình Bot Token hoặc Chat ID Telegram" }
        val zipFile = exportFullZip(ctx).getOrThrow()
        val items = MaterialInfoStore.loadAll(ctx)
        val totalPhotos = items.sumOf { it.photoCount }
        val syncedPhotos = items.sumOf { it.syncedPhotoCount() }
        val signEntries = ContainerSignStore.loadAll(ctx)
        val unsignedCnt = signEntries.count { !it.isSigned }
        val ts = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val sizeMb = String.format(Locale.US, "%.2f MB", zipFile.length() / (1024.0 * 1024.0))
        val caption = buildString {
            append("🛡️ BACKUP TOÀN BỘ APP SMART WAREHOUSE\n")
            append("🕒 Thời gian: $ts\n")
            append("📦 Thư viện liệu: ${items.size} mã ($syncedPhotos/$totalPhotos ảnh gốc trên Telegram)\n")
            append("✍️ Ký list công: ${signEntries.size} mục ($unsignedCnt chưa ký)\n")
            append("💾 Dung lượng gói: $sizeMb\n")
            append("ℹ️ Khôi phục file .zip này trên máy mới là dùng lại toàn bộ dữ liệu + Bot Telegram ngay.")
        }
        CloudVaultManager.uploadBackupArchive(ctx, zipFile, caption).getOrThrow()
        zipFile
    }

    fun importFullZip(ctx: Context, uri: Uri): Result<Int> = runCatching {
        val dataDir = File(ctx.applicationInfo.dataDir).canonicalFile
        val allowed = setOf("files", "shared_prefs", "databases")
        var clearedWal = false; var count = 0
        ctx.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    val name = e.name.replace('\\', '/').trimStart('/')
                    val top = name.substringBefore('/')
                    if (!e.isDirectory && top in allowed) {
                        if (top == "databases" && !clearedWal) {
                            clearedWal = true
                            File(dataDir, "databases").listFiles()?.forEach { f ->
                                if (f.name.endsWith("-wal") || f.name.endsWith("-shm")) f.delete()
                            }
                        }
                        val out = File(dataDir, name).canonicalFile
                        if (out.path.startsWith(dataDir.path + File.separator)) {
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { zis.copyTo(it) }
                            count++
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
        } ?: error("Không mở được file backup")
        if (count == 0) error("File .zip không đúng định dạng backup toàn app")
        count
    }

    fun restartApp(ctx: Context) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        } ?: return
        ctx.startActivity(intent)
        exitProcess(0)
    }
}

package com.smartwarehouse.scanner.search

import android.content.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.*
import java.util.zip.*
import kotlin.system.exitProcess

data class BackupResult(val fileName: String, val sizeBytes: Long, val fileCount: Int, val uri: Uri)

object AppBackupHelper {
    private const val META_FILE = "smartwarehouse_backup.meta"
    private const val MIME_ZIP = "application/zip"

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }

    fun estimateSizeBytes(ctx: Context, includeShip32Photos: Boolean): Long {
        val dataDir = ctx.filesDir.parentFile ?: return 0L
        var total = 0L
        fun walk(f: File, skipShip32: Boolean) {
            if (!f.exists() || !f.canRead()) return
            if (f.isDirectory) {
                if (skipShip32 && f.name == "ship32_photos") return
                f.listFiles()?.forEach { walk(it, skipShip32) }
            } else {
                total += f.length()
            }
        }
        walk(ctx.filesDir, !includeShip32Photos)
        walk(File(dataDir, "shared_prefs"), false)
        walk(File(dataDir, "databases"), false)
        return total
    }

    fun createAndSaveBackup(ctx: Context, includeShip32Photos: Boolean): Result<BackupResult> = runCatching {
        val dataDir = ctx.filesDir.parentFile ?: error("Không tìm thấy thư mục dữ liệu")
        val tag = if (includeShip32Photos) "DayDu" else "Nhe"
        val fileName = "Backup_Kho_${tag}_${ship32Fmt(System.currentTimeMillis(), "yyyyMMdd_HHmm")}.zip"
        val tmpZip = File(File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }, fileName)
        var count = 0
        val buf = ByteArray(16384)

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip))).use { zos ->
                zos.putNextEntry(ZipEntry(META_FILE))
                val meta = "app=SmartWarehouseScannerV3\ntime=${System.currentTimeMillis()}\nfull=$includeShip32Photos\n"
                zos.write(meta.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                fun addDir(dir: File, entryPrefix: String, skipShip32: Boolean) {
                    if (!dir.exists() || !dir.isDirectory) return
                    dir.listFiles()?.forEach { f ->
                        if (!f.exists() || !f.canRead()) return@forEach
                        val entryName = "$entryPrefix/${f.name}"
                        if (f.isDirectory) {
                            if (skipShip32 && f.name == "ship32_photos") return@forEach
                            addDir(f, entryName, skipShip32)
                        } else {
                            zos.putNextEntry(ZipEntry(entryName))
                            FileInputStream(f).use { fis ->
                                var n: Int
                                while (fis.read(buf).also { n = it } > 0) zos.write(buf, 0, n)
                            }
                            zos.closeEntry()
                            count++
                        }
                    }
                }

                addDir(ctx.filesDir, "files", !includeShip32Photos)
                addDir(File(dataDir, "shared_prefs"), "shared_prefs", false)
                addDir(File(dataDir, "databases"), "databases", false)
            }

            val finalSize = tmpZip.length()
            val outUri = saveZipToDownloads(ctx, fileName, tmpZip)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tmpZip.delete()
            BackupResult(fileName, finalSize, count, outUri)
        } catch (e: Throwable) {
            tmpZip.delete()
            throw e
        }
    }

    private fun saveZipToDownloads(ctx: Context, name: String, src: File): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, MIME_ZIP)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SmartWarehouseBackup")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file ZIP trong Download")
            r.openOutputStream(u)?.use { out -> FileInputStream(src).use { it.copyTo(out, 16384) } } ?: error("Không ghi được file ZIP")
            cv.clear(); cv.put(MediaStore.Downloads.IS_PENDING, 0); r.update(u, cv, null, null)
            return u
        }
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", src)
    }

    fun shareBackup(ctx: Context, uri: Uri, fileName: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_ZIP
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Lưu bản sao lưu lên Drive / Zalo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun restoreFromUri(ctx: Context, uri: Uri): Result<Int> = runCatching {
        val dataDir = ctx.filesDir.parentFile ?: error("Không tìm thấy thư mục dữ liệu")
        val stageDir = File(ctx.cacheDir, "restore_stage")
        if (stageDir.exists()) stageDir.deleteRecursively()
        stageDir.mkdirs()
        val stageCanon = stageDir.canonicalPath
        val buf = ByteArray(16384)
        var extracted = 0

        try {
            ctx.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val out = File(stageDir, entry.name)
                            if (!out.canonicalPath.startsWith(stageCanon + File.separator)) {
                                error("File ZIP không hợp lệ (đường dẫn bất thường)")
                            }
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { fos ->
                                var n: Int
                                while (zis.read(buf).also { n = it } > 0) fos.write(buf, 0, n)
                            }
                            extracted++
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: error("Không đọc được file ZIP đã chọn")

            if (!File(stageDir, META_FILE).exists()) {
                error("File ZIP này không phải bản sao lưu của SmartWarehouse!")
            }

            fun copyTree(src: File, dst: File) {
                if (!src.exists() || !src.isDirectory) return
                dst.mkdirs()
                src.listFiles()?.forEach { f ->
                    val target = File(dst, f.name)
                    if (f.isDirectory) copyTree(f, target)
                    else f.copyTo(target, overwrite = true)
                }
            }

            // Xóa file WAL/SHM cũ trước khi chép database để tránh lệch dữ liệu
            val dbDst = File(dataDir, "databases")
            val dbSrc = File(stageDir, "databases")
            if (dbSrc.exists() && dbDst.exists()) {
                dbDst.listFiles()?.filter { it.name.endsWith("-wal") || it.name.endsWith("-shm") }?.forEach { it.delete() }
            }

            copyTree(File(stageDir, "files"), ctx.filesDir)
            copyTree(File(stageDir, "shared_prefs"), File(dataDir, "shared_prefs"))
            copyTree(dbSrc, dbDst)

            // Chuẩn hóa lại đường dẫn ảnh nếu khôi phục sang điện thoại khác
            val newFilesPath = ctx.filesDir.absolutePath
            val pathRegex = Regex("/data/[^\"\\\\]+/files/(ship32_photos|material_info_photos)/")
            listOf("ship32_pallets.json", "material_info_db.json").forEach { name ->
                val jf = File(ctx.filesDir, name)
                if (jf.exists()) {
                    val fixed = pathRegex.replace(jf.readText()) { m -> "$newFilesPath/${m.groupValues[1]}/" }
                    jf.writeText(fixed)
                }
            }

            (extracted - 1).coerceAtLeast(0)
        } finally {
            stageDir.deleteRecursively()
        }
    }

    fun restartApp(ctx: Context) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(launch)
        exitProcess(0)
    }
}

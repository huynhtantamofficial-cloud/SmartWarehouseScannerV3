package com.smartwarehouse.scanner.search

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import org.json.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*

enum class PackType(val label: String, val isCustomDoc: Boolean = false) {
    FULL_BOX("Nguyên thùng", false),
    LOOSE("Liệu lẻ", false),
    BOM_SHEET("Tờ BOM", true),
    STATIONERY("Văn kiện - VPP", true),
    MISC_HANDWRITTEN("Hàng tạp / Viết tay", true)
}

enum class PalletStatus(val label: String) { DRAFT("Đang soạn"), SENT("Đã gửi") }

data class Ship32Item(
    val id: String = UUID.randomUUID().toString(),
    val code: String = "",
    val packType: PackType = PackType.FULL_BOX,
    val boxNo: String = "",
    val qty: String = "",
    val note: String = "",
    val photoPath: String? = null,
    val completed: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun isDone(): Boolean {
        if (completed) return true
        if (packType.isCustomDoc) return code.isNotBlank() || note.isNotBlank()
        return code.isNotBlank() && qty.isNotBlank()
    }

    fun isPhotoOnlySkipped(): Boolean = completed && code.isBlank() && qty.isBlank() && note.isBlank()
}

data class Ship32Pallet(
    val id: String = UUID.randomUUID().toString(),
    val dateKey: String = ship32Fmt(System.currentTimeMillis(), "yyyy-MM-dd"),
    val dateLabel: String = ship32Fmt(System.currentTimeMillis(), "dd/MM/yyyy"),
    val palletNumber: Int = 1,
    val items: List<Ship32Item> = emptyList(),
    val palletPhotoPaths: List<String> = emptyList(),
    val status: PalletStatus = PalletStatus.DRAFT,
    val createdAtMs: Long = System.currentTimeMillis(),
    val sentAtMs: Long? = null
) {
    fun timeLabel(): String = ship32Fmt(sentAtMs ?: createdAtMs, "HH:mm")
    fun monthStr(): String = ship32Fmt(sentAtMs ?: createdAtMs, "MM")
    fun yearStr(): String = ship32Fmt(sentAtMs ?: createdAtMs, "yyyy")
    fun allItemPhotoPaths(): List<String> = items.mapNotNull { it.photoPath }.filter { File(it).exists() }
    fun validPalletPhotos(): List<String> = palletPhotoPaths.filter { File(it).exists() }
    fun allPhotoPaths(): List<String> = allItemPhotoPaths() + validPalletPhotos()
    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val itemBlob = items.joinToString(" ") { "${it.code} ${it.boxNo} ${it.qty} ${it.note} ${it.packType.label}" }
        val blob = "pallet $palletNumber $dateLabel ${timeLabel()} ${status.label} $itemBlob".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class DayStorageInfo(val dateKey: String, val dateLabel: String, val photoCount: Int, val totalBytes: Long) {
    fun sizeLabel(): String = if (totalBytes >= 1024 * 1024) String.format(Locale.US, "%.1f MB", totalBytes / 1048576.0)
    else "${(totalBytes / 1024).coerceAtLeast(1)} KB"
}

fun ship32Fmt(ms: Long, pattern: String): String = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))

object Ship32Store {
    private fun dbFile(ctx: Context) = File(ctx.filesDir, "ship32_pallets.json")
    fun photoDir(ctx: Context) = File(ctx.filesDir, "ship32_photos").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    fun saveOriginalBytes(ctx: Context, bytes: ByteArray, forceRotateDeg: Int = 0): Result<String> = runCatching {
        val exifDeg = runCatching {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bd)
        val swapped = exifDeg == 90 || exifDeg == 270
        val effW = if (swapped) bd.outHeight else bd.outWidth
        val effH = if (swapped) bd.outWidth else bd.outHeight
        val totalDeg = (exifDeg + forceRotateDeg + if (effW > effH) 90 else 0) % 360
        val out = File(photoDir(ctx), "s32_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        if (totalDeg == 0) {
            out.writeBytes(bytes)
        } else {
            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Lỗi giải mã ảnh")
            val m = Matrix().apply { postRotate(totalDeg.toFloat()) }
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            src.recycle()
            out.outputStream().use { rotated.compress(Bitmap.CompressFormat.JPEG, 96, it) }
            rotated.recycle()
        }
        PhotoStampHelper.ensurePortrait(out.absolutePath)
        out.absolutePath
    }

    fun saveOriginalUri(ctx: Context, uri: Uri): Result<String> = runCatching {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Không đọc được ảnh")
        saveOriginalBytes(ctx, bytes).getOrThrow()
    }

    fun rotateSavedPhoto90(path: String): Boolean = runCatching {
        val f = File(path); if (!f.exists()) return false
        val src = BitmapFactory.decodeFile(path) ?: return false
        val m = Matrix().apply { postRotate(90f) }
        val rot = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        src.recycle()
        f.outputStream().use { rot.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        rot.recycle()
        true
    }.getOrDefault(false)

    fun loadAll(ctx: Context): List<Ship32Pallet> = runCatching {
        val f = dbFile(ctx); if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val iArr = o.optJSONArray("items") ?: JSONArray()
            val items = (0 until iArr.length()).map { j ->
                val io = iArr.getJSONObject(j)
                val pt = runCatching { PackType.valueOf(io.optString("packType")) }.getOrDefault(PackType.FULL_BOX)
                val c = io.optString("code")
                val q = io.optString("qty")
                val n = io.optString("note")
                val comp = io.optBoolean("completed", (c.isNotBlank() && q.isNotBlank()) || (pt.isCustomDoc && (c.isNotBlank() || n.isNotBlank())))
                Ship32Item(
                    id = io.optString("id").ifBlank { UUID.randomUUID().toString() },
                    code = c,
                    packType = pt,
                    boxNo = io.optString("boxNo"),
                    qty = q,
                    note = n,
                    photoPath = io.optString("photoPath").ifBlank { null },
                    completed = comp,
                    createdAtMs = io.optLong("createdAtMs")
                )
            }
            val pArr = o.optJSONArray("palletPhotoPaths") ?: JSONArray()
            val pPaths = (0 until pArr.length()).mapNotNull { k -> pArr.optString(k).ifBlank { null } }
            val sent = if (o.has("sentAtMs") && !o.isNull("sentAtMs")) o.optLong("sentAtMs") else null
            Ship32Pallet(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                dateKey = o.optString("dateKey"),
                dateLabel = o.optString("dateLabel"),
                palletNumber = o.optInt("palletNumber", 1),
                items = items,
                palletPhotoPaths = pPaths,
                status = runCatching { PalletStatus.valueOf(o.optString("status")) }.getOrDefault(PalletStatus.DRAFT),
                createdAtMs = o.optLong("createdAtMs"),
                sentAtMs = sent
            )
        }.sortedByDescending { it.createdAtMs }
    }.getOrDefault(emptyList())

    fun saveAll(ctx: Context, list: List<Ship32Pallet>) {
        val arr = JSONArray()
        list.forEach { p ->
            val iArr = JSONArray()
            p.items.forEach { it ->
                val io = JSONObject().put("id", it.id).put("code", it.code).put("packType", it.packType.name)
                    .put("boxNo", it.boxNo).put("qty", it.qty).put("note", it.note)
                    .put("completed", it.completed).put("createdAtMs", it.createdAtMs)
                if (!it.photoPath.isNullOrBlank()) io.put("photoPath", it.photoPath)
                iArr.put(io)
            }
            val o = JSONObject().put("id", p.id).put("dateKey", p.dateKey).put("dateLabel", p.dateLabel)
                .put("palletNumber", p.palletNumber).put("items", iArr)
                .put("palletPhotoPaths", JSONArray(p.palletPhotoPaths))
                .put("status", p.status.name).put("createdAtMs", p.createdAtMs)
            if (p.sentAtMs != null) o.put("sentAtMs", p.sentAtMs)
            arr.put(o)
        }
        dbFile(ctx).writeText(arr.toString())
    }

    fun createNewPallet(ctx: Context): Ship32Pallet {
        val now = System.currentTimeMillis()
        val dk = ship32Fmt(now, "yyyy-MM-dd")
        val all = loadAll(ctx)
        val nextNo = (all.filter { it.dateKey == dk }.maxOfOrNull { it.palletNumber } ?: 0) + 1
        val created = Ship32Pallet(dateKey = dk, dateLabel = ship32Fmt(now, "dd/MM/yyyy"), palletNumber = nextNo, createdAtMs = now)
        saveAll(ctx, listOf(created) + all)
        return created
    }

    fun updatePallet(ctx: Context, updated: Ship32Pallet): List<Ship32Pallet> =
        loadAll(ctx).map { if (it.id == updated.id) updated else it }.also { saveAll(ctx, it) }

    fun deletePallet(ctx: Context, palletId: String): List<Ship32Pallet> {
        val all = loadAll(ctx)
        all.firstOrNull { it.id == palletId }?.allPhotoPaths()?.forEach { File(it).delete() }
        return all.filterNot { it.id == palletId }.also { saveAll(ctx, it) }
    }

    fun getStorageByDay(ctx: Context): List<DayStorageInfo> {
        return loadAll(ctx).groupBy { it.dateKey }.mapNotNull { (dk, pallets) ->
            val files = pallets.flatMap { it.allPhotoPaths() }.distinct().map { File(it) }.filter { it.exists() }
            if (files.isEmpty()) null
            else DayStorageInfo(dk, pallets.first().dateLabel, files.size, files.sumOf { it.length() })
        }.sortedByDescending { it.dateKey }
    }

    fun deletePhotosForDate(ctx: Context, dateKey: String): Int {
        var count = 0
        val updated = loadAll(ctx).map { p ->
            if (p.dateKey != dateKey) p
            else {
                p.palletPhotoPaths.forEach { if (File(it).delete()) count++ }
                val newItems = p.items.map { it ->
                    if (!it.photoPath.isNullOrBlank() && File(it.photoPath).delete()) count++
                    it.copy(photoPath = null)
                }
                p.copy(items = newItems, palletPhotoPaths = emptyList())
            }
        }
        saveAll(ctx, updated)
        return count
    }
}

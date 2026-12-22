package com.smartwarehouse.scanner.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object GrabGpsFuelStore {
    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _isTrackingRunning = MutableStateFlow(false)
    val isTrackingRunning: StateFlow<Boolean> = _isTrackingRunning.asStateFlow()

    private fun tracksFile(ctx: Context) = File(ctx.filesDir, "grab_gps_tracks.json")
    private fun fuelFile(ctx: Context) = File(ctx.filesDir, "grab_fuel_logs.json")

    private var cachedMetersSinceLastFill: Double? = null
    private var lastDiskFlushMs = 0L

    fun setTrackingRunning(running: Boolean) {
        _isTrackingRunning.value = running
        _version.value = _version.value + 1
    }

    // ---- GPS Daily Tracks ----

    private fun loadTracksStateLocked(ctx: Context): Triple<Map<String, GpsDayTrack>, Double, Boolean> {
        val f = tracksFile(ctx)
        if (!f.exists()) return Triple(emptyMap(), 0.0, false)
        return runCatching {
            val root = JSONObject(f.readText())
            val sinceFillM = root.optDouble("metersSinceLastFill", 0.0).coerceAtLeast(0.0)
            val trackingDesired = root.optBoolean("trackingDesired", false)
            val daysObj = root.optJSONObject("days") ?: JSONObject()
            val map = mutableMapOf<String, GpsDayTrack>()
            val keys = daysObj.keys()
            while (keys.hasNext()) {
                val dk = keys.next()
                val o = daysObj.optJSONObject(dk) ?: continue
                val tArr = o.optJSONArray("trail") ?: JSONArray()
                val trail = buildList {
                    for (i in 0 until tArr.length()) {
                        val pt = tArr.optJSONArray(i) ?: continue
                        if (pt.length() >= 2) add(GpsTrailPoint(pt.optDouble(0), pt.optDouble(1)))
                    }
                }
                map[dk] = GpsDayTrack(
                    dayKey = dk,
                    dateLabel = o.optString("dateLabel", ""),
                    totalDistanceMeters = o.optDouble("totalDistanceMeters", 0.0).coerceAtLeast(0.0),
                    manualExtraKm = o.optDouble("manualExtraKm", 0.0).coerceAtLeast(0.0),
                    activeMovingSeconds = o.optLong("activeMovingSeconds", 0L).coerceAtLeast(0L),
                    maxSpeedKmh = o.optDouble("maxSpeedKmh", 0.0).toFloat(),
                    pointCount = o.optInt("pointCount", 0),
                    lastLat = if (o.has("lastLat") && !o.isNull("lastLat")) o.optDouble("lastLat") else null,
                    lastLng = if (o.has("lastLng") && !o.isNull("lastLng")) o.optDouble("lastLng") else null,
                    lastPointMs = o.optLong("lastPointMs", 0L),
                    trailPoints = trail
                )
            }
            Triple(map, sinceFillM, trackingDesired)
        }.getOrDefault(Triple(emptyMap(), 0.0, false))
    }

    private fun saveTracksStateLocked(ctx: Context, map: Map<String, GpsDayTrack>, metersSinceFill: Double, trackingDesired: Boolean) {
        val daysObj = JSONObject()
        map.entries.sortedByDescending { it.value.lastPointMs }.take(120).forEach { (dk, tr) ->
            val trailArr = JSONArray()
            tr.trailPoints.forEach { p ->
                trailArr.put(JSONArray().put(p.lat).put(p.lng))
            }
            val o = JSONObject()
                .put("dateLabel", tr.dateLabel)
                .put("totalDistanceMeters", tr.totalDistanceMeters)
                .put("manualExtraKm", tr.manualExtraKm)
                .put("activeMovingSeconds", tr.activeMovingSeconds)
                .put("maxSpeedKmh", tr.maxSpeedKmh.toDouble())
                .put("pointCount", tr.pointCount)
                .put("lastPointMs", tr.lastPointMs)
                .put("trail", trailArr)
            if (tr.lastLat != null) o.put("lastLat", tr.lastLat)
            if (tr.lastLng != null) o.put("lastLng", tr.lastLng)
            daysObj.put(dk, o)
        }
        val root = JSONObject()
            .put("metersSinceLastFill", metersSinceFill)
            .put("trackingDesired", trackingDesired)
            .put("days", daysObj)
        tracksFile(ctx).writeText(root.toString())
        cachedMetersSinceLastFill = metersSinceFill
    }

    fun getDayTrack(ctx: Context, dayKey: String): GpsDayTrack = synchronized(lock) {
        val (map, _, _) = loadTracksStateLocked(ctx)
        map[dayKey] ?: GpsDayTrack(dayKey = dayKey)
    }

    fun getAllDayKmMap(ctx: Context): Map<String, Double> = synchronized(lock) {
        val (map, _, _) = loadTracksStateLocked(ctx)
        map.mapValues { it.value.totalKm() }
    }

    fun getKmSinceLastFill(ctx: Context): Double = synchronized(lock) {
        val (_, sinceM, _) = loadTracksStateLocked(ctx)
        sinceM / 1000.0
    }

    fun recordGpsFix(ctx: Context, fix: GpsFix): Pair<GpsDayTrack, Double> {
        val result: Pair<GpsDayTrack, Double>
        synchronized(lock) {
            val dayKey = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(fix.timestampMs)
            val dateLbl = ship32Fmt(fix.timestampMs, "dd/MM/yyyy")
            val (map, sinceM, desired) = loadTracksStateLocked(ctx)
            val cur = map[dayKey] ?: GpsDayTrack(dayKey = dayKey, dateLabel = dateLbl)
            val eval = GrabGpsFuelLogic.evaluateNextGpsFix(cur, fix)
            val nextSinceM = sinceM + eval.addedMeters
            if (eval.accepted || eval.updatedTrack !== cur) {
                val nextMap = map + (dayKey to eval.updatedTrack.copy(dateLabel = dateLbl))
                val now = System.currentTimeMillis()
                if (eval.addedMeters > 0.0 || now - lastDiskFlushMs > 5_000L) {
                    saveTracksStateLocked(ctx, nextMap, nextSinceM, true)
                    lastDiskFlushMs = now
                }
            }
            result = eval.updatedTrack to (nextSinceM / 1000.0)
        }
        _version.value = _version.value + 1
        return result
    }

    fun addManualExtraKm(ctx: Context, dayKey: String, extraKm: Double) {
        if (extraKm <= 0.0) return
        synchronized(lock) {
            val (map, sinceM, desired) = loadTracksStateLocked(ctx)
            val cur = map[dayKey] ?: GpsDayTrack(dayKey = dayKey)
            val updated = cur.copy(manualExtraKm = cur.manualExtraKm + extraKm)
            saveTracksStateLocked(ctx, map + (dayKey to updated), sinceM + extraKm * 1000.0, desired)
        }
        _version.value = _version.value + 1
    }

    fun resetDayTrack(ctx: Context, dayKey: String) {
        synchronized(lock) {
            val (map, sinceM, desired) = loadTracksStateLocked(ctx)
            val nextMap = map - dayKey
            saveTracksStateLocked(ctx, nextMap, sinceM, desired)
        }
        _version.value = _version.value + 1
    }

    // ---- Fuel Fill-Ups & Vehicle Settings ----

    private fun loadFuelBundleLocked(ctx: Context): Pair<List<FuelFillRecord>, FuelVehicleSettings> {
        val f = fuelFile(ctx)
        if (!f.exists()) return emptyList<FuelFillRecord>() to FuelVehicleSettings()
        return runCatching {
            val root = JSONObject(f.readText())
            val sObj = root.optJSONObject("settings")
            val settings = if (sObj != null) {
                FuelVehicleSettings(
                    lastPricePerLiterVnd = sObj.optLong("lastPricePerLiterVnd", 21_500L).coerceAtLeast(1_000L),
                    fallbackFuelVndPerKm = sObj.optLong("fallbackFuelVndPerKm", 550L).coerceAtLeast(50L),
                    maintenanceVndPerKm = sObj.optLong("maintenanceVndPerKm", 200L).coerceAtLeast(0L)
                )
            } else FuelVehicleSettings()

            val arr = root.optJSONArray("fills") ?: JSONArray()
            val fills = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ts = o.optLong("timestampMs", System.currentTimeMillis())
                FuelFillRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    timestampMs = ts,
                    dayKey = o.optString("dayKey", "").ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(ts) },
                    dateLabel = o.optString("dateLabel", "").ifBlank { ship32Fmt(ts, "dd/MM/yyyy") },
                    timeLabel = o.optString("timeLabel", "").ifBlank { ship32Fmt(ts, "HH:mm") },
                    amountVnd = o.optLong("amountVnd", 0L).coerceAtLeast(0L),
                    pricePerLiterVnd = o.optLong("pricePerLiterVnd", 21_500L).coerceAtLeast(1_000L),
                    liters = o.optDouble("liters", 0.0).coerceAtLeast(0.0),
                    odoKm = if (o.has("odoKm") && !o.isNull("odoKm")) o.optDouble("odoKm") else null,
                    gpsKmSincePrev = o.optDouble("gpsKmSincePrev", 0.0).coerceAtLeast(0.0),
                    kmUsedForCalc = o.optDouble("kmUsedForCalc", 0.0).coerceAtLeast(0.0),
                    kmPerLiter = if (o.has("kmPerLiter") && !o.isNull("kmPerLiter")) o.optDouble("kmPerLiter") else null,
                    litersPer100Km = if (o.has("litersPer100Km") && !o.isNull("litersPer100Km")) o.optDouble("litersPer100Km") else null,
                    vndPerKm = if (o.has("vndPerKm") && !o.isNull("vndPerKm")) o.optDouble("vndPerKm") else null,
                    note = o.optString("note", ""),
                    syncedToExpense = o.optBoolean("syncedToExpense", true)
                )
            }.sortedByDescending { it.timestampMs }

            fills to settings
        }.getOrDefault(emptyList<FuelFillRecord>() to FuelVehicleSettings())
    }

    private fun saveFuelBundleLocked(ctx: Context, fills: List<FuelFillRecord>, settings: FuelVehicleSettings) {
        val arr = JSONArray()
        fills.take(300).forEach { r ->
            val o = JSONObject()
                .put("id", r.id)
                .put("timestampMs", r.timestampMs)
                .put("dayKey", r.dayKey)
                .put("dateLabel", r.dateLabel)
                .put("timeLabel", r.timeLabel)
                .put("amountVnd", r.amountVnd)
                .put("pricePerLiterVnd", r.pricePerLiterVnd)
                .put("liters", r.liters)
                .put("gpsKmSincePrev", r.gpsKmSincePrev)
                .put("kmUsedForCalc", r.kmUsedForCalc)
                .put("note", r.note)
                .put("syncedToExpense", r.syncedToExpense)
            if (r.odoKm != null) o.put("odoKm", r.odoKm)
            if (r.kmPerLiter != null) o.put("kmPerLiter", r.kmPerLiter)
            if (r.litersPer100Km != null) o.put("litersPer100Km", r.litersPer100Km)
            if (r.vndPerKm != null) o.put("vndPerKm", r.vndPerKm)
            arr.put(o)
        }
        val sObj = JSONObject()
            .put("lastPricePerLiterVnd", settings.lastPricePerLiterVnd)
            .put("fallbackFuelVndPerKm", settings.fallbackFuelVndPerKm)
            .put("maintenanceVndPerKm", settings.maintenanceVndPerKm)
        val root = JSONObject().put("settings", sObj).put("fills", arr)
        fuelFile(ctx).writeText(root.toString())
    }

    fun loadFuelRecords(ctx: Context): List<FuelFillRecord> = synchronized(lock) {
        loadFuelBundleLocked(ctx).first
    }

    fun loadFuelSettings(ctx: Context): FuelVehicleSettings = synchronized(lock) {
        loadFuelBundleLocked(ctx).second
    }

    fun saveFuelSettings(ctx: Context, settings: FuelVehicleSettings) {
        synchronized(lock) {
            val (fills, _) = loadFuelBundleLocked(ctx)
            saveFuelBundleLocked(ctx, fills, settings)
        }
        _version.value = _version.value + 1
    }

    fun getEfficiencySummary(ctx: Context, dayKey: String): FuelEfficiencySummary = synchronized(lock) {
        val (fills, settings) = loadFuelBundleLocked(ctx)
        val (tracksMap, sinceM, _) = loadTracksStateLocked(ctx)
        val todayKm = tracksMap[dayKey]?.totalKm() ?: 0.0
        GrabGpsFuelLogic.computeEfficiencySummary(
            fills = fills,
            settings = settings,
            kmSinceLastFill = sinceM / 1000.0,
            todayKm = todayKm
        )
    }

    /**
     * Ghi nhận 1 lần đổ xăng:
     * - Tự lấy km GPS chạy từ lần đổ trước (hoặc hiệu ODO nếu nhập) để tính km/lít, lít/100km, VNĐ/km.
     * - Đặt lại bộ đếm kmSinceLastFill về 0 để đo tiếp chu kỳ mới.
     * - Tùy chọn tự đẩy sang Chi tiêu Grab hôm nay (cập nhật Ảnh Tổng kết & Excel tuần luôn!).
     */
    fun recordFuelFill(
        ctx: Context,
        amountVnd: Long,
        pricePerLiterVnd: Long,
        odoKm: Double? = null,
        manualKmOverride: Double? = null,
        note: String = "",
        syncToGrabExpense: Boolean = true
    ): FuelFillRecord {
        val nowMs = System.currentTimeMillis()
        val dk = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(nowMs)
        val dl = ship32Fmt(nowMs, "dd/MM/yyyy")
        val tl = ship32Fmt(nowMs, "HH:mm")

        val created: FuelFillRecord
        synchronized(lock) {
            val (fills, settings) = loadFuelBundleLocked(ctx)
            val (tracksMap, sinceM, desired) = loadTracksStateLocked(ctx)
            val prevFill = fills.firstOrNull()
            created = GrabGpsFuelLogic.createFuelRecord(
                amountVnd = amountVnd,
                pricePerLiterVnd = pricePerLiterVnd,
                odoKm = odoKm,
                previousFill = prevFill,
                gpsKmSincePrev = sinceM / 1000.0,
                manualKmOverride = manualKmOverride,
                note = note,
                syncedToExpense = syncToGrabExpense,
                timestampMs = nowMs,
                dayKey = dk,
                dateLabel = dl,
                timeLabel = tl
            )
            val nextSettings = settings.copy(lastPricePerLiterVnd = pricePerLiterVnd.coerceAtLeast(1_000L))
            saveFuelBundleLocked(ctx, listOf(created) + fills, nextSettings)
            // Đặt lại bộ đếm km từ lần đổ gần nhất về 0 để đo cho lần đổ tiếp theo
            saveTracksStateLocked(ctx, tracksMap, 0.0, desired)
        }

        if (syncToGrabExpense && created.amountVnd > 0L) {
            val litStr = GrabGpsFuelLogic.formatLiters(created.liters)
            val extra = if (created.note.isNotBlank()) " • ${created.note}" else ""
            runCatching {
                GrabTikTokStore.commitNewRecord(
                    ctx = ctx,
                    tempPhotoPaths = emptyList(),
                    mainLine = "",
                    runningTotalLine = "",
                    dateTimeLine = "",
                    addressLine = "",
                    xFrac = 0.05f,
                    yFrac = 0.70f,
                    sizeScale = 1.0f,
                    fontIdx = 0,
                    textColorArgb = android.graphics.Color.WHITE,
                    withDarkBg = true,
                    stampAllPhotos = false,
                    selectedPhotoIndex = 0,
                    isIncome = false,
                    amountVnd = created.amountVnd,
                    caption = "Đổ xăng ($litStr)$extra",
                    location = "",
                    autoExportExcel = true,
                    timestampMs = nowMs
                )
            }
        }

        _version.value = _version.value + 1
        return created
    }

    fun deleteFuelRecord(ctx: Context, id: String) {
        synchronized(lock) {
            val (fills, settings) = loadFuelBundleLocked(ctx)
            saveFuelBundleLocked(ctx, fills.filterNot { it.id == id }, settings)
        }
        _version.value = _version.value + 1
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}

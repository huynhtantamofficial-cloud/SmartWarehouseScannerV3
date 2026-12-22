package com.smartwarehouse.scanner.search

import java.util.Locale
import java.util.UUID
import kotlin.math.*

data class GpsFix(
    val lat: Double,
    val lng: Double,
    val timestampMs: Long,
    val accuracyM: Float = 10f,
    val speedMps: Float = -1f // < 0 nghĩa là GPS chưa báo tốc độ tức thời
)

data class GpsTrailPoint(
    val lat: Double,
    val lng: Double
)

data class GpsDayTrack(
    val dayKey: String,
    val dateLabel: String = "",
    val totalDistanceMeters: Double = 0.0,
    val manualExtraKm: Double = 0.0,
    val activeMovingSeconds: Long = 0L,
    val maxSpeedKmh: Float = 0f,
    val pointCount: Int = 0,
    val lastLat: Double? = null,
    val lastLng: Double? = null,
    val lastPointMs: Long = 0L,
    val trailPoints: List<GpsTrailPoint> = emptyList()
) {
    fun totalKm(): Double = (totalDistanceMeters / 1000.0) + manualExtraKm
}

data class GpsFixEvaluation(
    val updatedTrack: GpsDayTrack,
    val addedMeters: Double,
    val accepted: Boolean,
    val rejectReason: String = ""
)

data class FuelFillRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val dayKey: String = "",
    val dateLabel: String = "",
    val timeLabel: String = "",
    val amountVnd: Long = 0L,
    val pricePerLiterVnd: Long = 21_500L,
    val liters: Double = 0.0,
    val odoKm: Double? = null,
    val gpsKmSincePrev: Double = 0.0,
    val kmUsedForCalc: Double = 0.0,
    val kmPerLiter: Double? = null,
    val litersPer100Km: Double? = null,
    val vndPerKm: Double? = null,
    val note: String = "",
    val syncedToExpense: Boolean = true
)

data class FuelVehicleSettings(
    val lastPricePerLiterVnd: Long = 21_500L,
    val fallbackFuelVndPerKm: Long = 550L,       // Mức ước tính khi chưa đủ 2 lần đổ xăng
    val maintenanceVndPerKm: Long = 200L         // Khấu hao nhớt, lốp, nhông sên dĩa/km
)

data class FuelEfficiencySummary(
    val totalFills: Int,
    val totalLiters: Double,
    val totalFuelSpentVnd: Long,
    val avgKmPerLiter: Double?,
    val avgLitersPer100Km: Double?,
    val effectiveFuelVndPerKm: Double,
    val maintenanceVndPerKm: Double,
    val kmSinceLastFill: Double,
    val estimatedFuelCostForTodayKmVnd: Long,
    val estimatedMaintenanceForTodayKmVnd: Long,
    val isMeasuredFromHistory: Boolean
) {
    fun totalVehicleCostPerKm(): Double = effectiveFuelVndPerKm + maintenanceVndPerKm
    fun totalEstimatedCostTodayVnd(): Long = estimatedFuelCostForTodayKmVnd + estimatedMaintenanceForTodayKmVnd
}

object GrabGpsFuelLogic {
    private const val EARTH_RADIUS_M = 6_371_000.0
    const val MAX_ACCEPTABLE_ACCURACY_M = 35f
    const val MIN_STEP_METERS = 5.0
    const val MAX_REALISTIC_SPEED_MPS = 45.0 // ~162 km/h (chặn nhảy tọa độ ảo)
    const val MAX_TRAIL_POINTS_PER_DAY = 650

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0).pow(2.0) + cos(rLat1) * cos(rLat2) * sin(dLng / 2.0).pow(2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_M * c
    }

    /**
     * Cộng dồn quãng đường theo từng đoạn nhỏ dọc đường đi thực tế (kiểu Relive/Strava):
     * - Bám sát từng khúc cua/ngã rẽ (KHÔNG đo đường chim bay từ đầu tới cuối).
     * - Lọc nhiễu khi đứng yên chờ đơn / dừng đèn đỏ (< 5m hoặc trôi chậm khi accuracy kém).
     * - Lọc nhảy điểm GPS đột biến (> 162 km/h).
     */
    fun evaluateNextGpsFix(track: GpsDayTrack, fix: GpsFix): GpsFixEvaluation {
        if (fix.accuracyM > MAX_ACCEPTABLE_ACCURACY_M) {
            return GpsFixEvaluation(track, 0.0, false, "Độ chính xác GPS yếu (${fix.accuracyM.toInt()}m)")
        }

        val prevLat = track.lastLat
        val prevLng = track.lastLng
        val prevMs = track.lastPointMs

        // Điểm neo đầu tiên trong ngày
        if (prevLat == null || prevLng == null || prevMs <= 0L) {
            val startTrail = if (track.trailPoints.isEmpty()) listOf(GpsTrailPoint(fix.lat, fix.lng)) else track.trailPoints
            val updated = track.copy(
                pointCount = track.pointCount + 1,
                lastLat = fix.lat,
                lastLng = fix.lng,
                lastPointMs = fix.timestampMs,
                trailPoints = startTrail
            )
            return GpsFixEvaluation(updated, 0.0, true, "Điểm neo bắt đầu")
        }

        val dtMs = fix.timestampMs - prevMs
        if (dtMs <= 500L) {
            return GpsFixEvaluation(track, 0.0, false, "Quá sát điểm trước")
        }

        val distM = haversineMeters(prevLat, prevLng, fix.lat, fix.lng)
        val dtSec = dtMs / 1000.0
        val impliedSpeedMps = distM / dtSec

        // Chặn nhảy điểm ảo (teleport khi chui hầm / mất sóng đột ngột rồi có lại)
        if (impliedSpeedMps > MAX_REALISTIC_SPEED_MPS) {
            val resetAnchor = track.copy(
                lastLat = fix.lat,
                lastLng = fix.lng,
                lastPointMs = fix.timestampMs
            )
            return GpsFixEvaluation(resetAnchor, 0.0, false, "Lọc nhảy tọa độ ảo")
        }

        // Chặn trôi GPS khi xe đang dừng chờ đơn/đèn đỏ
        if (distM < MIN_STEP_METERS) {
            return GpsFixEvaluation(track, 0.0, false, "Đứng yên (< 5m)")
        }
        val minDriftGuard = max(MIN_STEP_METERS, fix.accuracyM * 0.45)
        if (fix.speedMps in 0f..0.7f && distM < max(12.0, minDriftGuard)) {
            return GpsFixEvaluation(track, 0.0, false, "Lọc trôi tín hiệu khi dừng")
        }
        if (dtSec > 180.0 && distM > 2000.0) {
            // Tắt GPS hoặc mất sóng quá 3 phút rồi đi xa 2km -> đặt lại điểm neo tránh nối đường chim bay dài
            val reanchored = track.copy(
                lastLat = fix.lat,
                lastLng = fix.lng,
                lastPointMs = fix.timestampMs
            )
            return GpsFixEvaluation(reanchored, 0.0, false, "Đặt lại điểm neo sau mất sóng dài")
        }

        val effectiveSpeedMps = if (fix.speedMps > 0f) fix.speedMps.toDouble() else impliedSpeedMps
        val speedKmh = (effectiveSpeedMps * 3.6).toFloat()
        val addMovingSec = dtSec.roundToLong().coerceIn(1L, 30L)

        // Lưu lại vệt đường đi (lấy mẫu mỗi ~25m để vẽ mini-map kiểu Relive cực nhẹ bộ nhớ)
        val nextTrail = if (track.trailPoints.isEmpty()) {
            listOf(GpsTrailPoint(prevLat, prevLng), GpsTrailPoint(fix.lat, fix.lng))
        } else {
            val lastSaved = track.trailPoints.last()
            val dTrail = haversineMeters(lastSaved.lat, lastSaved.lng, fix.lat, fix.lng)
            if (dTrail >= 25.0) {
                (track.trailPoints + GpsTrailPoint(fix.lat, fix.lng)).takeLast(MAX_TRAIL_POINTS_PER_DAY)
            } else {
                track.trailPoints
            }
        }

        val updated = track.copy(
            totalDistanceMeters = track.totalDistanceMeters + distM,
            activeMovingSeconds = track.activeMovingSeconds + addMovingSec,
            maxSpeedKmh = max(track.maxSpeedKmh, speedKmh.coerceAtMost(140f)),
            pointCount = track.pointCount + 1,
            lastLat = fix.lat,
            lastLng = fix.lng,
            lastPointMs = fix.timestampMs,
            trailPoints = nextTrail
        )
        return GpsFixEvaluation(updated, distM, true)
    }

    /**
     * Tạo bản ghi đổ xăng và tự tính mức tiêu hao nhiên liệu so với lần đổ trước:
     * - Tự tính số lít = Tiền đổ / Giá 1 lít.
     * - Ưu tiên hiệu số ODO nếu có nhập ODO cho cả 2 lần; nếu không, dùng đúng quãng đường GPS thực tế đã chạy từ lần đổ trước!
     */
    fun createFuelRecord(
        amountVnd: Long,
        pricePerLiterVnd: Long,
        odoKm: Double?,
        previousFill: FuelFillRecord?,
        gpsKmSincePrev: Double,
        manualKmOverride: Double? = null,
        note: String = "",
        syncedToExpense: Boolean = true,
        timestampMs: Long = System.currentTimeMillis(),
        dayKey: String = "",
        dateLabel: String = "",
        timeLabel: String = ""
    ): FuelFillRecord {
        val safeAmt = amountVnd.coerceAtLeast(0L)
        val safePrice = pricePerLiterVnd.coerceAtLeast(1_000L)
        val liters = safeAmt.toDouble() / safePrice.toDouble()

        val odoDelta = if (odoKm != null && previousFill?.odoKm != null && odoKm > previousFill.odoKm) {
            odoKm - previousFill.odoKm
        } else null

        val kmUsed = when {
            manualKmOverride != null && manualKmOverride > 0.0 -> manualKmOverride
            odoDelta != null -> odoDelta
            gpsKmSincePrev > 0.0 -> gpsKmSincePrev
            else -> 0.0
        }

        val canCalc = kmUsed >= 1.0 && liters > 0.01
        val kmPerLiter = if (canCalc) kmUsed / liters else null
        val litersPer100 = if (canCalc) (liters / kmUsed) * 100.0 else null
        val vndPerKm = if (canCalc) safeAmt.toDouble() / kmUsed else null

        return FuelFillRecord(
            timestampMs = timestampMs,
            dayKey = dayKey,
            dateLabel = dateLabel,
            timeLabel = timeLabel,
            amountVnd = safeAmt,
            pricePerLiterVnd = safePrice,
            liters = liters,
            odoKm = odoKm,
            gpsKmSincePrev = gpsKmSincePrev.coerceAtLeast(0.0),
            kmUsedForCalc = kmUsed,
            kmPerLiter = kmPerLiter,
            litersPer100Km = litersPer100,
            vndPerKm = vndPerKm,
            note = note.trim(),
            syncedToExpense = syncedToExpense
        )
    }

    fun computeEfficiencySummary(
        fills: List<FuelFillRecord>,
        settings: FuelVehicleSettings,
        kmSinceLastFill: Double,
        todayKm: Double
    ): FuelEfficiencySummary {
        val valid = fills.filter { it.kmUsedForCalc >= 1.0 && it.liters > 0.01 }
        val totalKmCalc = valid.sumOf { it.kmUsedForCalc }
        val totalLitersCalc = valid.sumOf { it.liters }
        val totalCostCalc = valid.sumOf { it.amountVnd }

        val measured = totalKmCalc >= 2.0 && totalLitersCalc > 0.05
        val avgKmL = if (measured) totalKmCalc / totalLitersCalc else null
        val avgL100 = if (measured) (totalLitersCalc / totalKmCalc) * 100.0 else null
        val effectiveFuelPerKm = if (measured) {
            totalCostCalc.toDouble() / totalKmCalc
        } else {
            settings.fallbackFuelVndPerKm.toDouble()
        }
        val maintPerKm = settings.maintenanceVndPerKm.toDouble()
        val estFuelToday = (todayKm * effectiveFuelPerKm).roundToLong()
        val estMaintToday = (todayKm * maintPerKm).roundToLong()

        return FuelEfficiencySummary(
            totalFills = fills.size,
            totalLiters = fills.sumOf { it.liters },
            totalFuelSpentVnd = fills.sumOf { it.amountVnd },
            avgKmPerLiter = avgKmL,
            avgLitersPer100Km = avgL100,
            effectiveFuelVndPerKm = effectiveFuelPerKm,
            maintenanceVndPerKm = maintPerKm,
            kmSinceLastFill = kmSinceLastFill.coerceAtLeast(0.0),
            estimatedFuelCostForTodayKmVnd = estFuelToday,
            estimatedMaintenanceForTodayKmVnd = estMaintToday,
            isMeasuredFromHistory = measured
        )
    }

    fun formatKm(km: Double): String = String.format(Locale.US, "%.1f km", km.coerceAtLeast(0.0))
    fun formatLiters(l: Double): String = String.format(Locale.US, "%.2f lít", l.coerceAtLeast(0.0))
    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        return if (h > 0L) "${h}g ${m}p" else "${m} phút"
    }
}

package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test

class GrabGpsFuelLogicTest {

    @Test
    fun verifyRoadPolylineMeasuresActualCurvedRouteNotCrowFlies() {
        // L-shaped route: 1km North then 1km East.
        // Crow-flies distance = ~1.414 km; Actual road distance MUST be ~2.0 km!
        var track = GpsDayTrack(dayKey = "22thg12nam2026")
        val baseLat = 11.1000
        val baseLng = 106.6000
        var ts = 1_700_000_000_000L

        // Segment 1: Go North ~1.0 km in 10 steps (~100m each, every 10s -> 10 m/s = 36 km/h)
        for (i in 0..10) {
            val lat = baseLat + i * 0.0009 // ~100m per step
            val res = GrabGpsFuelLogic.evaluateNextGpsFix(
                track,
                GpsFix(lat, baseLng, ts, accuracyM = 8f, speedMps = 10f)
            )
            track = res.updatedTrack
            ts += 10_000L
        }
        // Segment 2: Turn right and go East ~1.0 km in 10 steps
        val northLat = baseLat + 10 * 0.0009
        for (i in 1..10) {
            val lng = baseLng + i * 0.000917 // ~100m at lat 11.1 deg
            val res = GrabGpsFuelLogic.evaluateNextGpsFix(
                track,
                GpsFix(northLat, lng, ts, accuracyM = 8f, speedMps = 10f)
            )
            track = res.updatedTrack
            ts += 10_000L
        }

        val crowFliesKm = GrabGpsFuelLogic.haversineMeters(baseLat, baseLng, northLat, baseLng + 10 * 0.000917) / 1000.0
        val roadKm = track.totalKm()
        assertTrue("Crow-flies should be ~1.41km, got $crowFliesKm", crowFliesKm in 1.35..1.48)
        assertTrue("Road polyline km must be ~2.0km (much greater than crow-flies!), got $roadKm", roadKm in 1.90..2.12)
        assertTrue("Should store downsampled trail points", track.trailPoints.size >= 10)
    }

    @Test
    fun verifyAntiDriftAndTeleportRejection() {
        var track = GpsDayTrack(dayKey = "22thg12nam2026")
        val t0 = 1_700_000_000_000L
        track = GrabGpsFuelLogic.evaluateNextGpsFix(track, GpsFix(11.1000, 106.6000, t0, 8f, 0f)).updatedTrack

        // 1. Bad accuracy (>35m) must be ignored
        val rBadAcc = GrabGpsFuelLogic.evaluateNextGpsFix(track, GpsFix(11.1010, 106.6000, t0 + 10_000L, 50f, 5f))
        assertFalse(rBadAcc.accepted)
        assertEquals(0.0, rBadAcc.addedMeters, 0.01)

        // 2. Tiny stationary drift (~2m) must be ignored
        val rDrift = GrabGpsFuelLogic.evaluateNextGpsFix(track, GpsFix(11.100018, 106.6000, t0 + 10_000L, 8f, 0.2f))
        assertFalse(rDrift.accepted)
        assertEquals(0.0, rDrift.addedMeters, 0.01)

        // 3. Impossible teleport (10km in 5 seconds) must NOT add distance
        val rTele = GrabGpsFuelLogic.evaluateNextGpsFix(track, GpsFix(11.2000, 106.6000, t0 + 5_000L, 10f, 10f))
        assertFalse(rTele.accepted)
        assertEquals(0.0, rTele.addedMeters, 0.01)
    }

    @Test
    fun verifyFuelConsumptionAndCostPerKmBetweenFillUps() {
        // Fill 1: baseline 50,000 VND @ 20,000 VND/L = 2.5 L, ODO 10,000 km
        val fill1 = GrabGpsFuelLogic.createFuelRecord(
            amountVnd = 50_000L,
            pricePerLiterVnd = 20_000L,
            odoKm = 10_000.0,
            previousFill = null,
            gpsKmSincePrev = 0.0
        )
        assertEquals(2.5, fill1.liters, 0.001)
        assertNull(fill1.kmPerLiter)

        // Fill 2: 60,000 VND @ 20,000 VND/L = 3.0 L after riding 120 km (GPS tracked)
        val fill2 = GrabGpsFuelLogic.createFuelRecord(
            amountVnd = 60_000L,
            pricePerLiterVnd = 20_000L,
            odoKm = null,
            previousFill = fill1,
            gpsKmSincePrev = 120.0
        )
        assertEquals(3.0, fill2.liters, 0.001)
        assertEquals(120.0, fill2.kmUsedForCalc, 0.001)
        assertEquals(40.0, fill2.kmPerLiter!!, 0.01)       // 120 km / 3 L = 40 km/L
        assertEquals(2.5, fill2.litersPer100Km!!, 0.01)    // 2.5 L/100km
        assertEquals(500.0, fill2.vndPerKm!!, 0.01)        // 60,000 / 120 = 500 VND/km

        val summary = GrabGpsFuelLogic.computeEfficiencySummary(
            fills = listOf(fill2, fill1),
            settings = FuelVehicleSettings(fallbackFuelVndPerKm = 600L, maintenanceVndPerKm = 200L),
            kmSinceLastFill = 45.0,
            todayKm = 80.0
        )
        assertTrue(summary.isMeasuredFromHistory)
        assertEquals(500.0, summary.effectiveFuelVndPerKm, 0.01)
        assertEquals(40_000L, summary.estimatedFuelCostForTodayKmVnd)  // 80 km * 500 = 40,000
        assertEquals(16_000L, summary.estimatedMaintenanceForTodayKmVnd) // 80 km * 200 = 16,000
    }
}

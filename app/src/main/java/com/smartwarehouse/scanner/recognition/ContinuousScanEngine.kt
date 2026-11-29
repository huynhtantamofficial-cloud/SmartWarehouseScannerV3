package com.smartwarehouse.scanner.recognition

import com.smartwarehouse.scanner.settings.ScanSettings

sealed class ScanDecision {
    data object Scanning : ScanDecision()
    data class Stabilizing(val label: ParsedLabel, val hits: Int, val required: Int) : ScanDecision()
    data class ConfirmedNew(val label: ParsedLabel) : ScanDecision()
    data class DuplicateBlocked(val label: ParsedLabel) : ScanDecision()
}

class ContinuousScanEngine {
    private var candidateFingerprint: String = ""
    private var consecutiveHits: Int = 0
    private var lastSavedFingerprint: String = ""
    private var lastSavedTimestamp: Long = 0L
    private var emptyFramesSinceLastSave: Int = 0

    @Synchronized
    fun reset() {
        candidateFingerprint = ""
        consecutiveHits = 0
        lastSavedFingerprint = ""
        lastSavedTimestamp = 0L
        emptyFramesSinceLastSave = 0
    }

    @Synchronized
    fun processFrame(label: ParsedLabel, settings: ScanSettings, nowMs: Long = System.currentTimeMillis()): ScanDecision {
        if (!label.hasValidContent()) {
            consecutiveHits = 0
            candidateFingerprint = ""
            emptyFramesSinceLastSave++
            // Khi tem cũ đã rời khỏi khung hình liên tiếp >= 5 frame, cho phép quét lại nếu đưa tem khác vào
            if (emptyFramesSinceLastSave >= 5) {
                lastSavedFingerprint = ""
            }
            return ScanDecision.Scanning
        }

        emptyFramesSinceLastSave = 0
        val fp = label.fingerprint()

        if (fp == candidateFingerprint) {
            consecutiveHits++
        } else {
            candidateFingerprint = fp
            consecutiveHits = 1
        }

        val required = settings.stabilityFrames.coerceAtLeast(1)
        if (consecutiveHits < required) {
            return ScanDecision.Stabilizing(label, consecutiveHits, required)
        }

        val cooldownMs = settings.cooldownSeconds * 1000L
        val isSameLabelStillInView = (fp == lastSavedFingerprint)
        val withinCooldown = (nowMs - lastSavedTimestamp) < cooldownMs

        if (settings.antiDuplicateEnabled && isSameLabelStillInView) {
            return ScanDecision.DuplicateBlocked(label)
        }
        if (!settings.antiDuplicateEnabled && isSameLabelStillInView && withinCooldown) {
            return ScanDecision.DuplicateBlocked(label)
        }

        lastSavedFingerprint = fp
        lastSavedTimestamp = nowMs
        consecutiveHits = 0
        return ScanDecision.ConfirmedNew(label)
    }
}

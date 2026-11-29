package com.smartwarehouse.scanner.database

import java.security.MessageDigest

object DataIntegrityManager {
    const val CURRENT_SCHEMA_VERSION = 1

    fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun computeZoneChecksum(
        recordId: String, name: String, description: String,
        schemaVersion: Int, createdAt: Long, updatedAt: Long
    ): String = sha256("ZONE|$recordId\vert{}$name|$description\vert{}$schemaVersion|$createdAt\vert{}$updatedAt")

    fun computeCartonChecksum(
        recordId: String, zoneId: String, materialCode: String, code: String,
        productName: String, specification: String, quantity: String, poNumber: String,
        lotNumber: String, date: String, supplier: String, barcodeValue: String,
        rawOcrText: String, status: String, schemaVersion: Int, createdAt: Long, updatedAt: Long
    ): String {
        val payload = listOf(
            "CARTON", recordId, zoneId, materialCode, code, productName,
            specification, quantity, poNumber, lotNumber, date, supplier,
            barcodeValue, rawOcrText, status, schemaVersion.toString(),
            createdAt.toString(), updatedAt.toString()
        ).joinToString("|")
        return sha256(payload)
    }

    fun computeHistoryChecksum(
        recordId: String, entityType: String, entityId: String,
        action: String, summary: String, timestamp: Long, schemaVersion: Int
    ): String = sha256("HISTORY|$recordId|$entityType\vert{}$entityId|$action\vert{}$summary|$timestamp\vert{}$schemaVersion")
}

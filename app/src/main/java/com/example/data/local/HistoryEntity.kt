package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local processing history record.
 * Privacy rule: never persists extracted sensitive metadata values (e.g. GPS coordinates or raw EXIF).
 */
@Entity(tableName = "processing_history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalFileName: String,
    val outputFileName: String,
    val operationType: String,
    val fileCategory: String,
    val status: String,
    val verificationStatus: String,
    val timestampMillis: Long,
    val originalSizeBytes: Long,
    val outputSizeBytes: Long,
    val removedFieldCount: Int,
    val durationMillis: Long,
    val outputUriString: String?,
    val outputFilePath: String?,
    val outputLocationLabel: String,
    val errorSummary: String? = null
)

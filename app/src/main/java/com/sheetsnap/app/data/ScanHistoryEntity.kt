package com.sheetsnap.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scan_history")
data class ScanHistoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val sheetCount: Int,
    val totalRows: Int,
    val totalCols: Int,
    val uncertainCount: Int,
    val averageConfidence: Float,
    val ocrLanguage: String,
    val sourceImagePath: String?,
    val processedImagePath: String?,
    val lastExportPath: String?,
    val lastExportFormat: String?,
    val workbookJson: String
)

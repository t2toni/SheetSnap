package com.sheetsnap.app.data

import android.content.Context
import com.sheetsnap.app.model.WorkbookData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ScanRepository(private val context: Context) {

    private val dao = AppDatabase.getInstance(context).scanHistoryDao()

    fun observeHistory(): Flow<List<ScanHistoryEntity>> = dao.observeAll()

    fun searchHistory(query: String): Flow<List<ScanHistoryEntity>> = dao.search(query)

    suspend fun loadWorkbook(id: String): WorkbookData? = withContext(Dispatchers.IO) {
        val entity = dao.getById(id) ?: return@withContext null
        runCatching { WorkbookCodec.decode(entity.workbookJson) }.getOrNull()
    }

    suspend fun saveWorkbook(workbook: WorkbookData) = withContext(Dispatchers.IO) {
        val entity = ScanHistoryEntity(
            id = workbook.id,
            title = workbook.title,
            createdAt = workbook.createdAt,
            updatedAt = workbook.updatedAt,
            sheetCount = workbook.sheets.size,
            totalRows = workbook.totalRows,
            totalCols = workbook.totalCols,
            uncertainCount = workbook.uncertainCount,
            averageConfidence = workbook.averageConfidence,
            ocrLanguage = workbook.ocrLanguage.name,
            sourceImagePath = workbook.sourceImagePath,
            processedImagePath = workbook.processedImagePath,
            lastExportPath = workbook.lastExportPath,
            lastExportFormat = workbook.lastExportFormat?.name,
            workbookJson = WorkbookCodec.encode(workbook)
        )
        dao.upsert(entity)
    }

    suspend fun duplicateWorkbook(id: String): WorkbookData? = withContext(Dispatchers.IO) {
        val original = loadWorkbook(id) ?: return@withContext null
        val now = System.currentTimeMillis()
        val copy = original.copy(
            id = UUID.randomUUID().toString(),
            title = "${original.title} (Copy)",
            createdAt = now,
            updatedAt = now,
            lastExportPath = null,
            lastExportFormat = null
        )
        saveWorkbook(copy)
        copy
    }

    suspend fun deleteScan(id: String) = withContext(Dispatchers.IO) {
        val entity = dao.getById(id)
        if (entity != null) {
            entity.sourceImagePath?.let { path -> runCatching { File(path).delete() } }
            entity.processedImagePath?.let { path -> runCatching { File(path).delete() } }
        }
        dao.deleteById(id)
    }

    suspend fun clearScanCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        val cacheDir = context.cacheDir
        cacheDir.listFiles()?.forEach { f ->
            freed += f.length()
            f.deleteRecursively()
        }
        freed
    }
}

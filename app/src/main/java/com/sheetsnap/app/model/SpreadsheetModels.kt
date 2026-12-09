package com.sheetsnap.app.model

import android.graphics.PointF
import android.graphics.Rect
import androidx.compose.runtime.Immutable

enum class ScanLanguage(val displayName: String, val subtitle: String) {
    ENGLISH("English (Fast Offline)", "Google ML Kit Latin OCR with element confidence"),
    TAMIL_ENGLISH("Tamil + English (Offline)", "Tesseract OCR for bilingual Tamil & English sheets"),
    TAMIL("Tamil (Offline)", "Tesseract OCR optimized for Tamil script")
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("Follow System"),
    LIGHT("Light Mode"),
    DARK("Dark Mode")
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel Workbook (.xlsx)"),
    CSV("csv", "text/csv", "CSV Spreadsheet (.csv)"),
    PDF("pdf", "application/pdf", "PDF Document (.pdf)")
}

enum class EnhancementMode(val displayName: String) {
    AUTO("Auto Scan"),
    CRISP_DOCUMENT("Crisp B&W / High Contrast"),
    BALANCED("Balanced Color")
}

enum class CellDataType {
    EMPTY,
    TEXT,
    NUMBER,
    CURRENCY,
    DATE
}

enum class CellAlignment {
    LEFT,
    CENTER,
    RIGHT
}

@Immutable
data class CellAddress(
    val row: Int,
    val col: Int
)

@Immutable
data class CellStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val alignment: CellAlignment = CellAlignment.LEFT,
    val bgColorHex: String? = null,
    val textColorHex: String? = null
)

@Immutable
data class CellData(
    val rawText: String = "",
    val dataType: CellDataType = CellDataType.EMPTY,
    val confidence: Float = 1.0f,
    val isUncertain: Boolean = false,
    val isHeader: Boolean = false,
    val style: CellStyle = CellStyle(),
    val normalizedRect: NormalizedRect? = null
)

@Immutable
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

@Immutable
data class MergedRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
) {
    fun contains(row: Int, col: Int): Boolean =
        row in startRow..endRow && col in startCol..endCol

    fun isOrigin(row: Int, col: Int): Boolean =
        row == startRow && col == startCol

    val rowSpan: Int get() = (endRow - startRow + 1).coerceAtLeast(1)
    val colSpan: Int get() = (endCol - startCol + 1).coerceAtLeast(1)
}

@Immutable
data class SheetData(
    val id: String,
    val name: String,
    val rows: Int,
    val cols: Int,
    val cells: Map<String, CellData> = emptyMap(),
    val mergedRegions: List<MergedRange> = emptyList(),
    val columnWidths: Map<Int, Float> = emptyMap(),
    val columnHeaders: Map<Int, String> = emptyMap(),
    val headerRowCount: Int = 1,
    val tableBoundsNormalized: NormalizedRect? = null
) {
    fun cellAt(row: Int, col: Int): CellData =
        cells[cellKey(row, col)] ?: CellData()

    fun headerLabel(col: Int): String =
        columnHeaders[col] ?: defaultColumnName(col)

    fun widthDp(col: Int): Float =
        columnWidths[col] ?: 116f

    fun findMergedRange(row: Int, col: Int): MergedRange? =
        mergedRegions.firstOrNull { it.contains(row, col) }

    fun uncertainCells(): List<Pair<CellAddress, CellData>> =
        cells.entries
            .mapNotNull { (key, cell) ->
                if (!cell.isUncertain) return@mapNotNull null
                val addr = parseCellKey(key) ?: return@mapNotNull null
                addr to cell
            }
            .sortedWith(compareBy({ it.first.row }, { it.first.col }))

    companion object {
        fun cellKey(row: Int, col: Int): String = "$row:$col"

        fun parseCellKey(key: String): CellAddress? {
            val parts = key.split(":")
            if (parts.size != 2) return null
            val r = parts[0].toIntOrNull() ?: return null
            val c = parts[1].toIntOrNull() ?: return null
            return CellAddress(r, c)
        }

        fun defaultColumnName(index: Int): String {
            var n = index
            val sb = StringBuilder()
            while (n >= 0) {
                sb.append(('A'.code + (n % 26)).toChar())
                n = (n / 26) - 1
            }
            return sb.reverse().toString()
        }
    }
}

@Immutable
data class WorkbookData(
    val id: String,
    val title: String,
    val sheets: List<SheetData>,
    val createdAt: Long,
    val updatedAt: Long,
    val sourceImagePath: String? = null,
    val processedImagePath: String? = null,
    val ocrLanguage: ScanLanguage = ScanLanguage.ENGLISH,
    val lastExportPath: String? = null,
    val lastExportFormat: ExportFormat? = null,
    val blurScore: Float = 100f
) {
    val totalRows: Int get() = sheets.sumOf { it.rows }
    val totalCols: Int get() = sheets.maxOfOrNull { it.cols } ?: 0
    val uncertainCount: Int get() = sheets.sumOf { sheet -> sheet.cells.values.count { it.isUncertain } }
    val averageConfidence: Float
        get() {
            val nonEmpty = sheets.flatMap { it.cells.values }.filter { it.rawText.isNotBlank() }
            if (nonEmpty.isEmpty()) return 1f
            return nonEmpty.map { it.confidence }.average().toFloat()
        }
}

data class OcrToken(
    val text: String,
    val boundingBox: Rect,
    val confidence: Float
)

data class DetectedTableRegion(
    val tableIndex: Int,
    val boundingBox: Rect,
    val gridRowYs: List<Float>,
    val gridColXs: List<Float>,
    val hasExplicitBorders: Boolean,
    val mergedRanges: List<MergedRange>
)

data class DocumentDetectionResult(
    val corners: List<PointF>, // Normalized 0f..1f in TL, TR, BR, BL order
    val detectedTableCount: Int,
    val estimatedBlurScore: Float,
    val skewAngleDegrees: Float
)

package com.sheetsnap.app.export

import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.WorkbookData
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/**
 * RFC 4180 compliant CSV exporter with UTF-8 BOM so Excel preserves Tamil & currency symbols.
 */
object CsvExporter {

    fun export(
        workbookData: WorkbookData,
        outputStream: OutputStream,
        sheetIndex: Int? = null
    ) {
        // Write UTF-8 BOM
        outputStream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        OutputStreamWriter(outputStream, StandardCharsets.UTF_8).use { writer ->
            val targetSheets = if (sheetIndex != null && sheetIndex in workbookData.sheets.indices) {
                listOf(workbookData.sheets[sheetIndex])
            } else {
                workbookData.sheets
            }

            targetSheets.forEachIndexed { idx, sheet ->
                if (targetSheets.size > 1) {
                    if (idx > 0) writer.append("\r\n")
                    writer.append(escapeCsv("--- ${sheet.name} ---")).append("\r\n")
                }
                writeSheet(sheet, writer)
            }
            writer.flush()
        }
    }

    private fun writeSheet(sheet: SheetData, writer: OutputStreamWriter) {
        for (r in 0 until sheet.rows) {
            val rowValues = (0 until sheet.cols).map { c ->
                val merge = sheet.findMergedRange(r, c)
                val value = if (merge == null || merge.isOrigin(r, c)) {
                    sheet.cellAt(r, c).rawText
                } else {
                    ""
                }
                escapeCsv(value)
            }
            writer.append(rowValues.joinToString(",")).append("\r\n")
        }
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needsQuotes) return value
        return "\"${value.replace("\"", "\"\"")}\""
    }
}

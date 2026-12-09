package com.sheetsnap.app.export

import com.sheetsnap.app.model.CellAlignment
import com.sheetsnap.app.model.CellData
import com.sheetsnap.app.model.CellDataType
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ocr.ValueClassifier
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.Font
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.IndexedColors
import org.apache.poi.ss.usermodel.VerticalAlignment
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFFont
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.OutputStream

/**
 * Generates genuine OOXML Excel (.xlsx) workbooks via Apache POI, preserving multiple sheets,
 * cell types (text, numbers, dates, currency), merged cells, column widths, header styling,
 * and basic cell formatting without calling java.awt-dependent autoSizeColumn.
 */
object XlsxExporter {

    fun export(
        workbookData: WorkbookData,
        outputStream: OutputStream,
        includeFormatting: Boolean = true,
        highlightUncertain: Boolean = false
    ) {
        val poiWorkbook = XSSFWorkbook()
        val styleCache = HashMap<StyleKey, XSSFCellStyle>()
        val creationHelper = poiWorkbook.creationHelper

        val usedNames = HashSet<String>()
        for ((index, sheetData) in workbookData.sheets.withIndex()) {
            val safeName = sanitizeSheetName(sheetData.name, index + 1, usedNames)
            usedNames.add(safeName)
            val poiSheet = poiWorkbook.createSheet(safeName)
            poiSheet.isDisplayGridlines = true

            // Write optional custom column header row only if user customized headers AND no header row exists
            val prependCustomHeaders = sheetData.headerRowCount == 0 && sheetData.columnHeaders.isNotEmpty()
            val rowOffset = if (prependCustomHeaders) 1 else 0

            if (prependCustomHeaders) {
                val headerRow = poiSheet.createRow(0)
                for (c in 0 until sheetData.cols) {
                    val cell = headerRow.createCell(c)
                    cell.setCellValue(sheetData.headerLabel(c))
                    if (includeFormatting) {
                        cell.cellStyle = getOrCreateStyle(
                            poiWorkbook,
                            styleCache,
                            StyleKey(
                                bold = true,
                                italic = false,
                                underline = false,
                                alignment = CellAlignment.CENTER,
                                isHeader = true,
                                isUncertainHighlight = false,
                                numberFormat = null
                            ),
                            creationHelper
                        )
                    }
                }
            }

            // Set column widths from tracked DP widths
            for (c in 0 until sheetData.cols) {
                val dpWidth = sheetData.widthDp(c)
                val chars = ((dpWidth - 16f) / 7.5f).coerceIn(8f, 45f)
                poiSheet.setColumnWidth(c, (chars * 256).toInt())
            }

            for (r in 0 until sheetData.rows) {
                val poiRow = poiSheet.createRow(r + rowOffset)
                var maxLines = 1
                for (c in 0 until sheetData.cols) {
                    val cellData = sheetData.cellAt(r, c)
                    val poiCell = poiRow.createCell(c)
                    val merge = sheetData.findMergedRange(r, c)

                    if (merge == null || merge.isOrigin(r, c)) {
                        maxLines = maxOf(maxLines, cellData.rawText.lines().size)
                        val formatStr = writeTypedValue(poiCell, cellData)
                        if (includeFormatting) {
                            poiCell.cellStyle = getOrCreateStyle(
                                poiWorkbook,
                                styleCache,
                                StyleKey(
                                    bold = cellData.style.bold || cellData.isHeader,
                                    italic = cellData.style.italic,
                                    underline = cellData.style.underline,
                                    alignment = cellData.style.alignment,
                                    isHeader = cellData.isHeader,
                                    isUncertainHighlight = highlightUncertain && cellData.isUncertain,
                                    numberFormat = formatStr
                                ),
                                creationHelper
                            )
                        }
                    } else if (includeFormatting) {
                        // Ensure merged slave cells also carry borders
                        poiCell.cellStyle = getOrCreateStyle(
                            poiWorkbook,
                            styleCache,
                            StyleKey(
                                bold = false,
                                italic = false,
                                underline = false,
                                alignment = cellData.style.alignment,
                                isHeader = cellData.isHeader,
                                isUncertainHighlight = false,
                                numberFormat = null
                            ),
                            creationHelper
                        )
                    }
                }
                if (maxLines > 1) {
                    poiRow.heightInPoints = (maxLines * 15f + 6f).coerceAtMost(160f)
                } else if (r < sheetData.headerRowCount) {
                    poiRow.heightInPoints = 24f
                }
            }

            // Apply merged cell regions
            for (merge in sheetData.mergedRegions) {
                if (merge.startRow in 0 until sheetData.rows &&
                    merge.endRow in merge.startRow until sheetData.rows &&
                    merge.startCol in 0 until sheetData.cols &&
                    merge.endCol in merge.startCol until sheetData.cols
                ) {
                    poiSheet.addMergedRegion(
                        CellRangeAddress(
                            merge.startRow + rowOffset,
                            merge.endRow + rowOffset,
                            merge.startCol,
                            merge.endCol
                        )
                    )
                }
            }
        }

        poiWorkbook.write(outputStream)
        outputStream.flush()
        poiWorkbook.close()
    }

    private fun writeTypedValue(
        poiCell: org.apache.poi.ss.usermodel.Cell,
        cellData: CellData
    ): String? {
        val text = cellData.rawText.trim()
        if (text.isEmpty() || cellData.dataType == CellDataType.EMPTY) {
            poiCell.setBlank()
            return null
        }

        return when (cellData.dataType) {
            CellDataType.NUMBER -> {
                val numeric = ValueClassifier.parseNumericValue(text)
                if (numeric != null) {
                    poiCell.setCellValue(numeric)
                    if (ValueClassifier.isPercentage(text)) "0.0%" else if (text.contains('.')) "#,##0.00" else "#,##0"
                } else {
                    poiCell.setCellValue(text)
                    null
                }
            }

            CellDataType.CURRENCY -> {
                val numeric = ValueClassifier.parseNumericValue(text)
                if (numeric != null) {
                    val symbol = ValueClassifier.detectCurrencySymbol(text)
                    poiCell.setCellValue(numeric)
                    "${symbol}#,##0.00"
                } else {
                    poiCell.setCellValue(text)
                    null
                }
            }

            CellDataType.DATE -> {
                val parsed = ValueClassifier.parseDate(text)
                if (parsed != null) {
                    poiCell.setCellValue(parsed)
                    "dd-mmm-yyyy"
                } else {
                    poiCell.setCellValue(text)
                    null
                }
            }

            CellDataType.TEXT, CellDataType.EMPTY -> {
                poiCell.setCellValue(text)
                null
            }
        }
    }

    private data class StyleKey(
        val bold: Boolean,
        val italic: Boolean,
        val underline: Boolean,
        val alignment: CellAlignment,
        val isHeader: Boolean,
        val isUncertainHighlight: Boolean,
        val numberFormat: String?
    )

    private fun getOrCreateStyle(
        workbook: XSSFWorkbook,
        cache: MutableMap<StyleKey, XSSFCellStyle>,
        key: StyleKey,
        creationHelper: org.apache.poi.ss.usermodel.CreationHelper
    ): XSSFCellStyle {
        return cache.getOrPut(key) {
            val style = workbook.createCellStyle()
            val font: XSSFFont = workbook.createFont()
            font.bold = key.bold
            font.italic = key.italic
            font.underline = if (key.underline) Font.U_SINGLE else Font.U_NONE
            font.fontName = "Calibri"
            font.fontHeightInPoints = 11

            if (key.isHeader) {
                font.color = IndexedColors.DARK_GREEN.index
                style.setFillForegroundColor(XSSFColor(byteArrayOf(0xE8.toByte(), 0xF5.toByte(), 0xE9.toByte()), null))
                style.fillPattern = FillPatternType.SOLID_FOREGROUND
            } else if (key.isUncertainHighlight) {
                style.setFillForegroundColor(XSSFColor(byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0xCD.toByte()), null))
                style.fillPattern = FillPatternType.SOLID_FOREGROUND
            }

            style.setFont(font)
            style.alignment = when (key.alignment) {
                CellAlignment.LEFT -> HorizontalAlignment.LEFT
                CellAlignment.CENTER -> HorizontalAlignment.CENTER
                CellAlignment.RIGHT -> HorizontalAlignment.RIGHT
            }
            style.verticalAlignment = VerticalAlignment.CENTER
            style.wrapText = true

            style.borderTop = BorderStyle.THIN
            style.borderBottom = if (key.isHeader) BorderStyle.MEDIUM else BorderStyle.THIN
            style.borderLeft = BorderStyle.THIN
            style.borderRight = BorderStyle.THIN
            style.topBorderColor = IndexedColors.GREY_40_PERCENT.index
            style.bottomBorderColor = if (key.isHeader) IndexedColors.GREEN.index else IndexedColors.GREY_40_PERCENT.index
            style.leftBorderColor = IndexedColors.GREY_40_PERCENT.index
            style.rightBorderColor = IndexedColors.GREY_40_PERCENT.index

            if (key.numberFormat != null) {
                style.dataFormat = creationHelper.createDataFormat().getFormat(key.numberFormat)
            }
            style
        }
    }

    private fun sanitizeSheetName(raw: String, fallbackIndex: Int, used: Set<String>): String {
        val cleaned = raw.replace(Regex("""[:\\/?*\[\]]"""), " ").trim()
            .ifEmpty { "Sheet $fallbackIndex" }
            .take(31)
        if (cleaned !in used) return cleaned
        var suffix = 2
        while (true) {
            val candidate = "${cleaned.take(27)} ($suffix)"
            if (candidate !in used) return candidate
            suffix++
        }
    }
}

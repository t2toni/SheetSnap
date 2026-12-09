package com.sheetsnap.app

import com.sheetsnap.app.export.CsvExporter
import com.sheetsnap.app.export.XlsxExporter
import com.sheetsnap.app.model.CellAlignment
import com.sheetsnap.app.model.CellDataType
import com.sheetsnap.app.model.MergedRange
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.SheetEditorOperations
import com.sheetsnap.app.model.SmartSheetCommandEngine
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ocr.TableBuilder
import com.sheetsnap.app.ocr.ValueClassifier
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class SheetSnapUnitTests {

    @Test
    fun valueClassifier_recognizesTypesAndSymbols() {
        assertEquals(CellDataType.EMPTY, ValueClassifier.classify("   "))
        assertEquals(CellDataType.CURRENCY, ValueClassifier.classify("₹1,250.50"))
        assertEquals(CellDataType.CURRENCY, ValueClassifier.classify("$49.99"))
        assertEquals(CellDataType.CURRENCY, ValueClassifier.classify("Rs. 450"))
        assertEquals("₹", ValueClassifier.detectCurrencySymbol("₹1,250.50"))
        assertEquals(1250.50, ValueClassifier.parseNumericValue("₹1,250.50")!!, 0.001)

        assertEquals(CellDataType.DATE, ValueClassifier.classify("01/12/2026"))
        assertEquals(CellDataType.DATE, ValueClassifier.classify("2026-12-01"))
        assertEquals(CellDataType.DATE, ValueClassifier.classify("15-Jan-2026"))

        assertEquals(CellDataType.NUMBER, ValueClassifier.classify("1,450"))
        assertEquals(CellDataType.NUMBER, ValueClassifier.classify("98.5%"))
        assertEquals(CellDataType.TEXT, ValueClassifier.classify("Quarterly Revenue"))
    }

    @Test
    fun sheetEditorOperations_handlesEditsMergesAndSearchReplace() {
        var sheet = TableBuilder.createEmptySheet("Sales", rows = 4, cols = 3)
        sheet = SheetEditorOperations.updateCellText(sheet, 0, 0, "Item")
        sheet = SheetEditorOperations.updateCellText(sheet, 0, 1, "Q1")
        sheet = SheetEditorOperations.updateCellText(sheet, 0, 2, "Q2")
        sheet = SheetEditorOperations.updateCellText(sheet, 1, 0, "Rice Bag")
        sheet = SheetEditorOperations.updateCellText(sheet, 1, 1, "₹500")

        sheet = SheetEditorOperations.addRow(sheet, 2)
        assertEquals(5, sheet.rows)

        sheet = SheetEditorOperations.addColumn(sheet, 3)
        assertEquals(4, sheet.cols)

        sheet = SheetEditorOperations.mergeRange(sheet, MergedRange(0, 1, 0, 2))
        assertEquals(1, sheet.mergedRegions.size)
        assertEquals("Q1 Q2", sheet.cellAt(0, 1).rawText)

        sheet = SheetEditorOperations.updateRangeStyle(sheet, MergedRange(1, 1, 1, 1)) {
            it.copy(bold = true, alignment = CellAlignment.RIGHT)
        }
        assertTrue(sheet.cellAt(1, 1).style.bold)
        assertEquals(CellAlignment.RIGHT, sheet.cellAt(1, 1).style.alignment)

        val (replaced, count) = SheetEditorOperations.searchAndReplace(sheet, "Rice", "Wheat")
        assertEquals(1, count)
        assertEquals("Wheat Bag", replaced.cellAt(1, 0).rawText)

        val unmerged = SheetEditorOperations.unmergeAt(replaced, 0, 2)
        assertTrue(unmerged.mergedRegions.isEmpty())
    }

    @Test
    fun xlsxAndCsvExporter_preservesWorkbookStructureAndTypes() {
        var sheet1 = TableBuilder.createEmptySheet("Summary", rows = 3, cols = 3)
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 0, 0, "Report Title")
        sheet1 = SheetEditorOperations.mergeRange(sheet1, MergedRange(0, 0, 0, 2))
        sheet1 = SheetEditorOperations.updateRangeStyle(sheet1, MergedRange(0, 0, 0, 0)) {
            it.copy(bold = true, italic = true, underline = true, alignment = CellAlignment.CENTER)
        }
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 1, 0, "பொருள் / Item")
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 1, 1, "₹1,200.00")
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 1, 2, "2026-12-01")
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 2, 0, "Qty")
        sheet1 = SheetEditorOperations.updateCellText(sheet1, 2, 1, "42")
        sheet1 = SheetEditorOperations.setColumnWidth(sheet1, 0, 180f)

        val sheet2 = TableBuilder.createEmptySheet("Details", rows = 2, cols = 2)
        val workbook = WorkbookData(
            id = "wb-1",
            title = "Test Workbook",
            sheets = listOf(sheet1, sheet2),
            createdAt = 1000L,
            updatedAt = 2000L
        )

        val xlsxOut = ByteArrayOutputStream()
        XlsxExporter.export(workbook, xlsxOut, includeFormatting = true, highlightUncertain = false)
        val xlsxBytes = xlsxOut.toByteArray()
        assertTrue(xlsxBytes.isNotEmpty())

        val readBack = XSSFWorkbook(ByteArrayInputStream(xlsxBytes))
        assertEquals(2, readBack.numberOfSheets)
        val readSheet = readBack.getSheet("Summary")
        assertNotNull(readSheet)
        assertEquals(1, readSheet.numMergedRegions)
        assertEquals("Report Title", readSheet.getRow(0).getCell(0).stringCellValue)
        assertEquals(HorizontalAlignment.CENTER, readSheet.getRow(0).getCell(0).cellStyle.alignment)
        assertEquals("பொருள் / Item", readSheet.getRow(1).getCell(0).stringCellValue)
        assertEquals(1200.0, readSheet.getRow(1).getCell(1).numericCellValue, 0.01)
        assertEquals(42.0, readSheet.getRow(2).getCell(1).numericCellValue, 0.01)
        readBack.close()

        val csvOut = ByteArrayOutputStream()
        CsvExporter.export(workbook, csvOut)
        val csvText = csvOut.toString("UTF-8")
        assertTrue(csvText.contains("Report Title"))
        assertTrue(csvText.contains("பொருள் / Item"))
        assertFalse(csvText.isBlank())
    }

    @Test
    fun removeDuplicateRows_andAppendSheetRows_preserveHeadersAndRemoveRepeats() {
        var page1 = TableBuilder.createEmptySheet("Page 1", rows = 5, cols = 3)
        page1 = SheetEditorOperations.updateCellText(page1, 0, 0, "EMPNAME")
        page1 = SheetEditorOperations.updateCellText(page1, 0, 1, "TICKETNO")
        page1 = SheetEditorOperations.updateCellText(page1, 0, 2, "DEPT")
        page1 = SheetEditorOperations.updateCellText(page1, 1, 0, "AMARA A")
        page1 = SheetEditorOperations.updateCellText(page1, 1, 1, "DPS00121")
        page1 = SheetEditorOperations.updateCellText(page1, 1, 2, "PERS")
        page1 = SheetEditorOperations.updateCellText(page1, 2, 0, "amara  a")
        page1 = SheetEditorOperations.updateCellText(page1, 2, 1, "DPS00121")
        page1 = SheetEditorOperations.updateCellText(page1, 2, 2, "PERS")
        page1 = SheetEditorOperations.updateCellText(page1, 3, 0, "ANAND K")
        page1 = SheetEditorOperations.updateCellText(page1, 3, 1, "DPS00122")
        page1 = SheetEditorOperations.updateCellText(page1, 3, 2, "PERS")
        page1 = SheetEditorOperations.updateCellText(page1, 4, 0, "ANAND K")
        page1 = SheetEditorOperations.updateCellText(page1, 4, 1, "DPS00122")
        page1 = SheetEditorOperations.updateCellText(page1, 4, 2, "PERS")

        var page2 = TableBuilder.createEmptySheet("Page 2", rows = 3, cols = 3)
        page2 = SheetEditorOperations.updateCellText(page2, 0, 0, "EMPNAME")
        page2 = SheetEditorOperations.updateCellText(page2, 0, 1, "TICKETNO")
        page2 = SheetEditorOperations.updateCellText(page2, 0, 2, "DEPT")
        page2 = SheetEditorOperations.updateCellText(page2, 1, 0, "ANAND K")
        page2 = SheetEditorOperations.updateCellText(page2, 1, 1, "DPS00122")
        page2 = SheetEditorOperations.updateCellText(page2, 1, 2, "PERS")
        page2 = SheetEditorOperations.updateCellText(page2, 2, 0, "BALA V")
        page2 = SheetEditorOperations.updateCellText(page2, 2, 1, "SAD00014")
        page2 = SheetEditorOperations.updateCellText(page2, 2, 2, "GEN")

        val combined = SheetEditorOperations.appendSheetRows(page1, page2)
        // Repeated header from page2 skipped -> 5 + 2 = 7 rows
        assertEquals(7, combined.rows)
        assertEquals("BALA V", combined.cellAt(6, 0).rawText)

        val (deduped, removedCount) = SheetEditorOperations.removeDuplicateRows(
            sheet = combined,
            ignoreCase = true,
            normalizeWhitespace = true,
            keyColumn = null,
            removeBlankRows = false
        )
        assertEquals(3, removedCount)
        assertEquals(4, deduped.rows) // Header + AMARA A + ANAND K + BALA V
        assertEquals("EMPNAME", deduped.cellAt(0, 0).rawText)
        assertEquals("BALA V", deduped.cellAt(3, 0).rawText)
    }

    @Test
    fun smartSheetCommandEngine_cleansEmptyCellsColsRows_andKeepsSelectedOnly() {
        var sheet = TableBuilder.createEmptySheet("Raw", rows = 4, cols = 4)
        // Col 0 empty, Col 1 = EMPNAME, Col 2 empty gap on row 1, Col 3 = TICKETNO
        sheet = SheetEditorOperations.updateCellText(sheet, 0, 1, "EMPNAME")
        sheet = SheetEditorOperations.updateCellText(sheet, 0, 3, "TICKETNO")
        sheet = SheetEditorOperations.updateCellText(sheet, 1, 1, "AMARA A")
        sheet = SheetEditorOperations.updateCellText(sheet, 1, 3, "DPS00121")
        // Row 2 completely blank
        sheet = SheetEditorOperations.updateCellText(sheet, 3, 1, "ANAND K")
        sheet = SheetEditorOperations.updateCellText(sheet, 3, 3, "DPS00122")

        // 1. Remove extra empty cells, columns, rows
        val cleanedRes = SmartSheetCommandEngine.execute(sheet, "remove extra empty cells, columns, rows")
        assertTrue(cleanedRes.applied)
        assertEquals(3, cleanedRes.sheet.rows)
        assertEquals(2, cleanedRes.sheet.cols)
        assertEquals("EMPNAME", cleanedRes.sheet.cellAt(0, 0).rawText)
        assertEquals("TICKETNO", cleanedRes.sheet.cellAt(0, 1).rawText)
        assertEquals("ANAND K", cleanedRes.sheet.cellAt(2, 0).rawText)

        // 2. Get first two rows only
        val twoRowsRes = SmartSheetCommandEngine.execute(cleanedRes.sheet, "get first 2 rows only")
        assertTrue(twoRowsRes.applied)
        assertEquals(2, twoRowsRes.sheet.rows)

        // 3. Get selected columns only ("these two columns only")
        var wide = TableBuilder.createEmptySheet("Wide", rows = 2, cols = 4)
        wide = SheetEditorOperations.updateCellText(wide, 0, 0, "SNO")
        wide = SheetEditorOperations.updateCellText(wide, 0, 1, "EMPNAME")
        wide = SheetEditorOperations.updateCellText(wide, 0, 2, "TICKETNO")
        wide = SheetEditorOperations.updateCellText(wide, 0, 3, "DEPT")
        val selColsRes = SmartSheetCommandEngine.execute(
            wide,
            "get these two columns only",
            selection = MergedRange(0, 1, 1, 2)
        )
        assertTrue(selColsRes.applied)
        assertEquals(2, selColsRes.sheet.cols)
        assertEquals("EMPNAME", selColsRes.sheet.cellAt(0, 0).rawText)
        assertEquals("TICKETNO", selColsRes.sheet.cellAt(0, 1).rawText)

        // 4. Keep by column header names
        val namedRes = SmartSheetCommandEngine.execute(wide, "get SNO and DEPT only")
        assertTrue(namedRes.applied)
        assertEquals(2, namedRes.sheet.cols)
        assertEquals("SNO", namedRes.sheet.cellAt(0, 0).rawText)
        assertEquals("DEPT", namedRes.sheet.cellAt(0, 1).rawText)
    }
}

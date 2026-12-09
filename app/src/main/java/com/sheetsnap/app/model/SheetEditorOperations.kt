package com.sheetsnap.app.model

import com.sheetsnap.app.ocr.ValueClassifier
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

object SheetEditorOperations {

    fun updateCellText(sheet: SheetData, row: Int, col: Int, newText: String): SheetData {
        val merge = sheet.findMergedRange(row, col)
        val targetRow = merge?.startRow ?: row
        val targetCol = merge?.startCol ?: col
        val key = SheetData.cellKey(targetRow, targetCol)
        val existing = sheet.cellAt(targetRow, targetCol)
        val trimmed = newText
        val newType = ValueClassifier.classify(trimmed)
        val updated = existing.copy(
            rawText = trimmed,
            dataType = newType,
            confidence = 1.0f,
            isUncertain = false,
            style = existing.style.copy(
                alignment = if (existing.rawText.isEmpty() && existing.style == CellStyle()) {
                    ValueClassifier.defaultAlignmentFor(newType, existing.isHeader)
                } else {
                    existing.style.alignment
                }
            )
        )
        val nextCells = sheet.cells.toMutableMap()
        nextCells[key] = updated
        return sheet.copy(cells = nextCells)
    }

    fun updateRangeStyle(
        sheet: SheetData,
        range: MergedRange,
        transform: (CellStyle) -> CellStyle
    ): SheetData {
        val nextCells = sheet.cells.toMutableMap()
        for (r in range.startRow..range.endRow) {
            for (c in range.startCol..range.endCol) {
                val merge = sheet.findMergedRange(r, c)
                if (merge != null && !merge.isOrigin(r, c)) continue
                val key = SheetData.cellKey(r, c)
                val existing = sheet.cellAt(r, c)
                nextCells[key] = existing.copy(style = transform(existing.style))
            }
        }
        return sheet.copy(cells = nextCells)
    }

    fun addRow(sheet: SheetData, insertAt: Int = sheet.rows): SheetData {
        val idx = insertAt.coerceIn(0, sheet.rows)
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            val newRow = if (addr.row >= idx) addr.row + 1 else addr.row
            nextCells[SheetData.cellKey(newRow, addr.col)] = cell
        }
        val nextMerges = sheet.mergedRegions.map { m ->
            when {
                m.endRow < idx -> m
                m.startRow >= idx -> m.copy(startRow = m.startRow + 1, endRow = m.endRow + 1)
                else -> m.copy(endRow = m.endRow + 1)
            }
        }
        return sheet.copy(
            rows = sheet.rows + 1,
            cells = nextCells,
            mergedRegions = nextMerges
        )
    }

    fun deleteRow(sheet: SheetData, rowIndex: Int): SheetData {
        if (sheet.rows <= 1 || rowIndex !in 0 until sheet.rows) return sheet
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            if (addr.row == rowIndex) continue
            val newRow = if (addr.row > rowIndex) addr.row - 1 else addr.row
            nextCells[SheetData.cellKey(newRow, addr.col)] = cell
        }
        val nextMerges = sheet.mergedRegions.mapNotNull { m ->
            when {
                m.endRow < rowIndex -> m
                m.startRow > rowIndex -> m.copy(startRow = m.startRow - 1, endRow = m.endRow - 1)
                m.rowSpan <= 1 -> null
                m.startRow == rowIndex -> m.copy(endRow = m.endRow - 1)
                else -> m.copy(endRow = m.endRow - 1)
            }
        }.filter { it.rowSpan > 1 || it.colSpan > 1 }

        val nextHeaderRows = if (rowIndex < sheet.headerRowCount) {
            (sheet.headerRowCount - 1).coerceAtLeast(0)
        } else sheet.headerRowCount

        return sheet.copy(
            rows = sheet.rows - 1,
            cells = nextCells,
            mergedRegions = nextMerges,
            headerRowCount = nextHeaderRows
        )
    }

    fun addColumn(sheet: SheetData, insertAt: Int = sheet.cols): SheetData {
        val idx = insertAt.coerceIn(0, sheet.cols)
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            val newCol = if (addr.col >= idx) addr.col + 1 else addr.col
            nextCells[SheetData.cellKey(addr.row, newCol)] = cell
        }
        val nextWidths = HashMap<Int, Float>()
        for ((c, w) in sheet.columnWidths) {
            nextWidths[if (c >= idx) c + 1 else c] = w
        }
        nextWidths[idx] = 116f

        val nextHeaders = HashMap<Int, String>()
        for ((c, h) in sheet.columnHeaders) {
            nextHeaders[if (c >= idx) c + 1 else c] = h
        }

        val nextMerges = sheet.mergedRegions.map { m ->
            when {
                m.endCol < idx -> m
                m.startCol >= idx -> m.copy(startCol = m.startCol + 1, endCol = m.endCol + 1)
                else -> m.copy(endCol = m.endCol + 1)
            }
        }

        return sheet.copy(
            cols = sheet.cols + 1,
            cells = nextCells,
            columnWidths = nextWidths,
            columnHeaders = nextHeaders,
            mergedRegions = nextMerges
        )
    }

    fun deleteColumn(sheet: SheetData, colIndex: Int): SheetData {
        if (sheet.cols <= 1 || colIndex !in 0 until sheet.cols) return sheet
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            if (addr.col == colIndex) continue
            val newCol = if (addr.col > colIndex) addr.col - 1 else addr.col
            nextCells[SheetData.cellKey(addr.row, newCol)] = cell
        }
        val nextWidths = HashMap<Int, Float>()
        for ((c, w) in sheet.columnWidths) {
            if (c == colIndex) continue
            nextWidths[if (c > colIndex) c - 1 else c] = w
        }
        val nextHeaders = HashMap<Int, String>()
        for ((c, h) in sheet.columnHeaders) {
            if (c == colIndex) continue
            nextHeaders[if (c > colIndex) c - 1 else c] = h
        }
        val nextMerges = sheet.mergedRegions.mapNotNull { m ->
            when {
                m.endCol < colIndex -> m
                m.startCol > colIndex -> m.copy(startCol = m.startCol - 1, endCol = m.endCol - 1)
                m.colSpan <= 1 -> null
                else -> m.copy(endCol = m.endCol - 1)
            }
        }.filter { it.rowSpan > 1 || it.colSpan > 1 }

        return sheet.copy(
            cols = sheet.cols - 1,
            cells = nextCells,
            columnWidths = nextWidths,
            columnHeaders = nextHeaders,
            mergedRegions = nextMerges
        )
    }

    fun renameColumnHeader(sheet: SheetData, colIndex: Int, newName: String): SheetData {
        if (colIndex !in 0 until sheet.cols) return sheet
        val trimmed = newName.trim()
        val nextHeaders = sheet.columnHeaders.toMutableMap()
        if (trimmed.isEmpty()) {
            nextHeaders.remove(colIndex)
        } else {
            nextHeaders[colIndex] = trimmed
        }
        var updated = sheet.copy(columnHeaders = nextHeaders)
        if (updated.headerRowCount > 0 && trimmed.isNotEmpty()) {
            updated = updateCellText(updated, 0, colIndex, trimmed)
        }
        return updated
    }

    fun setColumnWidth(sheet: SheetData, colIndex: Int, widthDp: Float): SheetData {
        val nextWidths = sheet.columnWidths.toMutableMap()
        nextWidths[colIndex] = widthDp.coerceIn(56f, 360f)
        return sheet.copy(columnWidths = nextWidths)
    }

    fun mergeRange(sheet: SheetData, selection: MergedRange): SheetData {
        val r0 = min(selection.startRow, selection.endRow).coerceIn(0, sheet.rows - 1)
        val c0 = min(selection.startCol, selection.endCol).coerceIn(0, sheet.cols - 1)
        val r1 = max(selection.startRow, selection.endRow).coerceIn(0, sheet.rows - 1)
        val c1 = max(selection.startCol, selection.endCol).coerceIn(0, sheet.cols - 1)
        if (r0 == r1 && c0 == c1) return sheet

        val normalized = MergedRange(r0, c0, r1, c1)
        // Remove any existing merges intersecting this range
        val remainingMerges = sheet.mergedRegions.filterNot { m ->
            m.startRow <= r1 && m.endRow >= r0 && m.startCol <= c1 && m.endCol >= c0
        }

        val combinedParts = mutableListOf<String>()
        val nextCells = sheet.cells.toMutableMap()
        val firstCell = sheet.cellAt(r0, c0)

        for (r in r0..r1) {
            for (c in c0..c1) {
                val cell = sheet.cellAt(r, c)
                if (cell.rawText.isNotBlank()) {
                    combinedParts.add(cell.rawText.trim())
                }
                if (r != r0 || c != c0) {
                    nextCells.remove(SheetData.cellKey(r, c))
                }
            }
        }

        val mergedText = combinedParts.joinToString(" ").trim()
        val mergedType = ValueClassifier.classify(mergedText)
        nextCells[SheetData.cellKey(r0, c0)] = firstCell.copy(
            rawText = mergedText,
            dataType = mergedType,
            isUncertain = false
        )

        return sheet.copy(
            cells = nextCells,
            mergedRegions = remainingMerges + normalized
        )
    }

    fun unmergeAt(sheet: SheetData, row: Int, col: Int): SheetData {
        val target = sheet.findMergedRange(row, col) ?: return sheet
        return sheet.copy(mergedRegions = sheet.mergedRegions.filterNot { it == target })
    }

    fun findMatches(sheet: SheetData, query: String, caseSensitive: Boolean = false): List<CellAddress> {
        if (query.isEmpty()) return emptyList()
        val matches = mutableListOf<CellAddress>()
        for (r in 0 until sheet.rows) {
            for (c in 0 until sheet.cols) {
                val text = sheet.cellAt(r, c).rawText
                if (text.contains(query, ignoreCase = !caseSensitive)) {
                    matches.add(CellAddress(r, c))
                }
            }
        }
        return matches
    }

    fun searchAndReplace(
        sheet: SheetData,
        query: String,
        replacement: String,
        caseSensitive: Boolean = false
    ): Pair<SheetData, Int> {
        if (query.isEmpty()) return sheet to 0
        var updated = sheet
        var count = 0
        for (r in 0 until sheet.rows) {
            for (c in 0 until sheet.cols) {
                val merge = sheet.findMergedRange(r, c)
                if (merge != null && !merge.isOrigin(r, c)) continue
                val text = sheet.cellAt(r, c).rawText
                if (text.contains(query, ignoreCase = !caseSensitive)) {
                    val replaced = text.replace(query, replacement, ignoreCase = !caseSensitive)
                    updated = updateCellText(updated, r, c, replaced)
                    count++
                }
            }
        }
        return updated to count
    }

    fun addSheet(workbook: WorkbookData, name: String? = null): WorkbookData {
        val nextNum = workbook.sheets.size + 1
        val sheetName = name?.takeIf { it.isNotBlank() } ?: "Sheet $nextNum"
        val newSheet = SheetData(
            id = UUID.randomUUID().toString(),
            name = sheetName,
            rows = 10,
            cols = 6,
            columnWidths = (0 until 6).associateWith { 116f },
            headerRowCount = 1
        )
        return workbook.copy(
            sheets = workbook.sheets + newSheet,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun deleteSheet(workbook: WorkbookData, sheetId: String): WorkbookData {
        if (workbook.sheets.size <= 1) return workbook
        return workbook.copy(
            sheets = workbook.sheets.filterNot { it.id == sheetId },
            updatedAt = System.currentTimeMillis()
        )
    }

    fun renameSheet(workbook: WorkbookData, sheetId: String, newName: String): WorkbookData {
        val trimmed = newName.trim().ifEmpty { return workbook }
        return workbook.copy(
            sheets = workbook.sheets.map {
                if (it.id == sheetId) it.copy(name = trimmed) else it
            },
            updatedAt = System.currentTimeMillis()
        )
    }

    fun findDuplicateRowIndices(
        sheet: SheetData,
        ignoreCase: Boolean = true,
        normalizeWhitespace: Boolean = true,
        keyColumn: Int? = null,
        includeBlankRows: Boolean = false
    ): List<Int> {
        if (sheet.rows <= 1) return emptyList()
        val startRow = sheet.headerRowCount.coerceIn(0, sheet.rows)
        val seen = HashSet<String>()
        val duplicates = mutableListOf<Int>()

        for (r in startRow until sheet.rows) {
            val isRowBlank = (0 until sheet.cols).all { c -> sheet.cellAt(r, c).rawText.isBlank() }
            if (isRowBlank) {
                if (includeBlankRows) duplicates.add(r)
                continue
            }
            val key = buildRowKey(sheet, r, ignoreCase, normalizeWhitespace, keyColumn)
            if (key.isEmpty()) {
                if (includeBlankRows) duplicates.add(r)
                continue
            }
            if (!seen.add(key)) {
                duplicates.add(r)
            }
        }
        return duplicates
    }

    fun removeDuplicateRows(
        sheet: SheetData,
        ignoreCase: Boolean = true,
        normalizeWhitespace: Boolean = true,
        keyColumn: Int? = null,
        removeBlankRows: Boolean = false
    ): Pair<SheetData, Int> {
        val dupIndices = findDuplicateRowIndices(
            sheet = sheet,
            ignoreCase = ignoreCase,
            normalizeWhitespace = normalizeWhitespace,
            keyColumn = keyColumn,
            includeBlankRows = removeBlankRows
        ).toHashSet()

        if (dupIndices.isEmpty()) return sheet to 0

        val keptRows = (0 until sheet.rows).filter { it !in dupIndices }
        if (keptRows.isEmpty()) return sheet to 0

        val rowMapping = keptRows.withIndex().associate { (newR, oldR) -> oldR to newR }
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            val newRow = rowMapping[addr.row] ?: continue
            nextCells[SheetData.cellKey(newRow, addr.col)] = cell
        }

        val nextMerges = sheet.mergedRegions.mapNotNull { m ->
            val mappedRows = (m.startRow..m.endRow).mapNotNull { rowMapping[it] }
            if (mappedRows.isEmpty()) null
            else MergedRange(
                startRow = mappedRows.min(),
                startCol = m.startCol,
                endRow = mappedRows.max(),
                endCol = m.endCol
            )
        }.filter { it.rowSpan > 1 || it.colSpan > 1 }

        val updated = sheet.copy(
            rows = keptRows.size,
            cells = nextCells,
            mergedRegions = nextMerges
        )
        return updated to dupIndices.size
    }

    fun appendSheetRows(target: SheetData, addition: SheetData): SheetData {
        if (addition.rows <= 0) return target
        // Skip repeated header row if addition's row 0 matches target's row 0
        var startRow = 0
        if (target.rows > 0 && addition.rows > 1 && target.headerRowCount > 0) {
            val colsToCompare = min(target.cols, addition.cols)
            val targetHdr = (0 until colsToCompare).map { c ->
                target.cellAt(0, c).rawText.trim().lowercase()
            }
            val addHdr = (0 until colsToCompare).map { c ->
                addition.cellAt(0, c).rawText.trim().lowercase()
            }
            val nonBlankMatch = targetHdr.zip(addHdr).count { (a, b) -> a.isNotEmpty() && a == b }
            if (nonBlankMatch >= max(1, colsToCompare / 2)) {
                startRow = 1
            }
        }

        val addedRowCount = (addition.rows - startRow).coerceAtLeast(0)
        if (addedRowCount == 0) return target

        val newCols = max(target.cols, addition.cols)
        val rowOffset = target.rows - startRow
        val nextCells = target.cells.toMutableMap()

        for (r in startRow until addition.rows) {
            for (c in 0 until addition.cols) {
                val merge = addition.findMergedRange(r, c)
                if (merge != null && !merge.isOrigin(r, c)) continue
                val cell = addition.cellAt(r, c)
                val destRow = r + rowOffset
                val destCell = if (r == 0 && startRow == 0) {
                    cell
                } else {
                    cell.copy(
                        isHeader = false,
                        style = cell.style.copy(bgColorHex = null)
                    )
                }
                nextCells[SheetData.cellKey(destRow, c)] = destCell
            }
        }

        val nextWidths = target.columnWidths.toMutableMap()
        for (c in 0 until newCols) {
            nextWidths[c] = max(target.widthDp(c), addition.widthDp(c))
        }

        val nextMerges = target.mergedRegions + addition.mergedRegions.mapNotNull { m ->
            if (m.endRow < startRow) null
            else MergedRange(
                startRow = max(m.startRow, startRow) + rowOffset,
                startCol = m.startCol,
                endRow = m.endRow + rowOffset,
                endCol = m.endCol
            )
        }

        return target.copy(
            rows = target.rows + addedRowCount,
            cols = newCols,
            cells = nextCells,
            mergedRegions = nextMerges,
            columnWidths = nextWidths
        )
    }

    private fun buildRowKey(
        sheet: SheetData,
        row: Int,
        ignoreCase: Boolean,
        normalizeWhitespace: Boolean,
        keyColumn: Int?
    ): String {
        val cols = if (keyColumn != null && keyColumn in 0 until sheet.cols) {
            listOf(keyColumn)
        } else {
            (0 until sheet.cols).toList()
        }
        val parts = cols.map { c ->
            var text = sheet.cellAt(row, c).rawText.trim()
            if (normalizeWhitespace) {
                text = text.replace(Regex("""\s+"""), " ")
            }
            if (ignoreCase) {
                text = text.lowercase()
            }
            text
        }
        return if (parts.all { it.isEmpty() }) "" else parts.joinToString("\u0001")
    }
}

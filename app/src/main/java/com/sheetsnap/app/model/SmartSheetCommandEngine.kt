package com.sheetsnap.app.model

import com.sheetsnap.app.ocr.ValueClassifier
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class SmartCommandResult(
    val sheet: SheetData,
    val summary: String,
    val applied: Boolean
)

/**
 * Fully offline natural-language command engine for cleaning, filtering, reshaping,
 * and transforming extracted spreadsheet tables.
 */
object SmartSheetCommandEngine {

    fun execute(
        sheet: SheetData,
        rawCommand: String,
        selection: MergedRange? = null
    ): SmartCommandResult {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) {
            return SmartCommandResult(sheet, "Enter a command to transform the sheet.", false)
        }
        val lower = cmd.lowercase(Locale.ENGLISH)

        // 1. Replace X with Y
        val replaceMatch = Regex("""^replace\s+['"]?(.+?)['"]?\s+(?:with|by|->|to)\s+['"]?(.*?)['"]?$""", RegexOption.IGNORE_CASE)
            .find(cmd)
        if (replaceMatch != null) {
            val findText = replaceMatch.groupValues[1]
            val replaceText = replaceMatch.groupValues[2]
            val (updated, count) = SheetEditorOperations.searchAndReplace(sheet, findText, replaceText)
            return SmartCommandResult(
                updated,
                "Replaced \"$findText\" in $count cell(s).",
                count > 0
            )
        }

        // 2. Remove duplicates / repeated data
        if (lower.contains("duplicate") || lower.contains("repeat")) {
            val mentionedCols = extractColumnIndices(cmd, sheet, selection)
            val keyCol = if (mentionedCols.size == 1) mentionedCols.first() else null
            val (updated, removed) = SheetEditorOperations.removeDuplicateRows(
                sheet = sheet,
                ignoreCase = true,
                normalizeWhitespace = true,
                keyColumn = keyCol,
                removeBlankRows = lower.contains("empty") || lower.contains("blank")
            )
            val scope = if (keyCol != null) " by column ${sheet.headerLabel(keyCol)}" else ""
            return SmartCommandResult(
                updated,
                if (removed > 0) "Removed $removed duplicate row(s)$scope." else "No duplicate rows found$scope.",
                removed > 0
            )
        }

        // 3. Remove empty cells / columns / rows / clean up
        if ((lower.contains("remove") || lower.contains("delete") || lower.contains("clean") || lower.contains("drop") || lower.contains("strip") || lower.contains("trim")) &&
            (lower.contains("empty") || lower.contains("blank") || lower.contains("clean"))
        ) {
            return executeCleanEmpty(sheet, lower)
        }

        // 4. Trim / fix extra spaces
        if (lower.contains("space") || lower.trim() == "trim") {
            return trimAllCellSpaces(sheet)
        }

        // 5. Keep / Get ONLY specific columns or rows ("get these two columns only", "keep EMPNAME and TICKETNO only", "get first 2 rows")
        val isFilterOnly = lower.contains("only") || lower.startsWith("keep ") || lower.startsWith("get ") || lower.startsWith("extract ")
        if (isFilterOnly && (lower.contains("col") || lower.contains("row") || hasExplicitHeaderMentions(cmd, sheet))) {
            return executeKeepOnly(sheet, cmd, lower, selection)
        }

        // 6. Delete specific columns or rows ("delete col C", "remove row 5")
        if ((lower.contains("delete") || lower.contains("remove")) && (lower.contains("col") || lower.contains("row"))) {
            return executeDeleteSpecific(sheet, cmd, lower, selection)
        }

        // 7. Sort rows by column ("sort by A", "sort by EMPNAME desc")
        if (lower.contains("sort")) {
            val cols = extractColumnIndices(cmd, sheet, selection)
            val sortCol = cols.firstOrNull() ?: 0
            val descending = lower.contains("desc") || lower.contains("z-a") || lower.contains("reverse")
            return sortDataRows(sheet, sortCol, descending)
        }

        // 8. Merge two columns ("merge col A and B", "combine A and B")
        if (lower.contains("merge") || lower.contains("combine")) {
            val cols = extractColumnIndices(cmd, sheet, selection)
            if (cols.size >= 2) {
                return mergeColumns(sheet, cols[0], cols[1])
            }
            if (selection != null && (selection.rowSpan > 1 || selection.colSpan > 1)) {
                return SmartCommandResult(
                    SheetEditorOperations.mergeRange(sheet, selection),
                    "Merged selected range.",
                    true
                )
            }
        }

        // 9. Case transforms ("uppercase", "lowercase", "title case")
        if (lower.contains("uppercase") || lower.contains("lowercase") || lower.contains("title case")) {
            val cols = extractColumnIndices(cmd, sheet, selection)
            val targetCols = if (cols.isNotEmpty()) cols else (0 until sheet.cols).toList()
            return transformCase(sheet, targetCols, lower)
        }

        return SmartCommandResult(
            sheet,
            "Try commands like: \"remove empty cells, columns, rows\", \"get columns A and B only\", \"get first 2 rows\", \"remove duplicates\", or \"sort by A\".",
            false
        )
    }

    private fun executeCleanEmpty(sheet: SheetData, lower: String): SmartCommandResult {
        var current = sheet
        var compactedCells = 0
        var removedCols = 0
        var removedRows = 0

        val wantsCells = lower.contains("cell")
        val wantsCols = lower.contains("col") || lower.contains("all") || lower.contains("clean") || (!lower.contains("row") && !wantsCells)
        val wantsRows = lower.contains("row") || lower.contains("all") || lower.contains("clean") || (!lower.contains("col") && !wantsCells)

        if (wantsCells) {
            val (compacted, shifted) = compactEmptyCellsInRows(current)
            current = compacted
            compactedCells = shifted
        }
        if (wantsCols) {
            val (trimmedC, cCount) = removeAllEmptyColumns(current)
            current = trimmedC
            removedCols = cCount
        }
        if (wantsRows) {
            val (trimmedR, rCount) = removeAllEmptyRows(current)
            current = trimmedR
            removedRows = rCount
        }

        val parts = mutableListOf<String>()
        if (removedRows > 0) parts.add("$removedRows empty row(s)")
        if (removedCols > 0) parts.add("$removedCols empty column(s)")
        if (compactedCells > 0) parts.add("shifted $compactedCells cell(s) to close empty gaps")

        return if (parts.isEmpty()) {
            SmartCommandResult(sheet, "Sheet is already clean—no empty rows, columns, or gaps found.", false)
        } else {
            SmartCommandResult(current, "Cleaned ${parts.joinToString(", ")}.", true)
        }
    }

    private fun compactEmptyCellsInRows(sheet: SheetData): Pair<SheetData, Int> {
        if (sheet.mergedRegions.isNotEmpty()) return sheet to 0
        val nextCells = HashMap<String, CellData>()
        var shifted = 0

        for (r in 0 until sheet.rows) {
            val nonEmpty = (0 until sheet.cols)
                .map { c -> c to sheet.cellAt(r, c) }
                .filter { (_, cell) -> cell.rawText.isNotBlank() }

            if (nonEmpty.size == sheet.cols) {
                for ((c, cell) in nonEmpty) {
                    nextCells[SheetData.cellKey(r, c)] = cell
                }
            } else {
                nonEmpty.forEachIndexed { newC, (oldC, cell) ->
                    if (newC != oldC) shifted++
                    nextCells[SheetData.cellKey(r, newC)] = cell
                }
            }
        }
        if (shifted == 0) return sheet to 0
        return sheet.copy(cells = nextCells) to shifted
    }

    private fun removeAllEmptyColumns(sheet: SheetData): Pair<SheetData, Int> {
        if (sheet.cols <= 1) return sheet to 0
        val keepCols = (0 until sheet.cols).filter { c ->
            (0 until sheet.rows).any { r -> sheet.cellAt(r, c).rawText.isNotBlank() }
        }
        if (keepCols.isEmpty() || keepCols.size == sheet.cols) return sheet to 0
        val filtered = filterColumns(sheet, keepCols)
        return filtered to (sheet.cols - keepCols.size)
    }

    private fun removeAllEmptyRows(sheet: SheetData): Pair<SheetData, Int> {
        if (sheet.rows <= 1) return sheet to 0
        val keepRows = (0 until sheet.rows).filter { r ->
            (0 until sheet.cols).any { c -> sheet.cellAt(r, c).rawText.isNotBlank() }
        }
        if (keepRows.isEmpty() || keepRows.size == sheet.rows) return sheet to 0
        val filtered = filterRows(sheet, keepRows)
        return filtered to (sheet.rows - keepRows.size)
    }

    private fun executeKeepOnly(
        sheet: SheetData,
        cmd: String,
        lower: String,
        selection: MergedRange?
    ): SmartCommandResult {
        val mentionsBoth = lower.contains("row") && lower.contains("col")
        val wantsCols = lower.contains("col") || (!lower.contains("row") && hasExplicitHeaderMentions(cmd, sheet))
        val wantsRows = lower.contains("row")

        var current = sheet
        val notes = mutableListOf<String>()

        if (wantsCols) {
            val cols = resolveKeepColumns(cmd, lower, current, selection)
            if (cols.isNotEmpty() && cols.size < current.cols) {
                current = filterColumns(current, cols)
                notes.add("kept ${cols.size} column(s)")
            } else if (!mentionsBoth && cols.isEmpty()) {
                return SmartCommandResult(
                    sheet,
                    "Specify which columns to keep (e.g., \"get columns A and B only\" or select them first).",
                    false
                )
            }
        }

        if (wantsRows) {
            val rows = resolveKeepRows(cmd, lower, current, selection)
            if (rows.isNotEmpty() && rows.size < current.rows) {
                current = filterRows(current, rows)
                notes.add("kept ${rows.size} row(s)")
            } else if (!mentionsBoth && rows.isEmpty()) {
                return SmartCommandResult(
                    sheet,
                    "Specify which rows to keep (e.g., \"get rows 1 and 2 only\" or select rows first).",
                    false
                )
            }
        }

        return if (notes.isEmpty()) {
            SmartCommandResult(sheet, "Nothing changed (all requested rows/columns are already active).", false)
        } else {
            SmartCommandResult(current, "Filtered sheet: ${notes.joinToString(" and ")}.", true)
        }
    }

    private fun executeDeleteSpecific(
        sheet: SheetData,
        cmd: String,
        lower: String,
        selection: MergedRange?
    ): SmartCommandResult {
        if (lower.contains("col")) {
            val toDelete = extractColumnIndices(cmd, sheet, selection).toSet()
            if (toDelete.isEmpty()) return SmartCommandResult(sheet, "No matching columns found to delete.", false)
            val keep = (0 until sheet.cols).filter { it !in toDelete }
            if (keep.isEmpty()) return SmartCommandResult(sheet, "Cannot delete every column.", false)
            return SmartCommandResult(filterColumns(sheet, keep), "Deleted ${toDelete.size} column(s).", true)
        }
        if (lower.contains("row")) {
            val toDelete = extractRowIndices(cmd, lower, sheet, selection).toSet()
            if (toDelete.isEmpty()) return SmartCommandResult(sheet, "No matching rows found to delete.", false)
            val keep = (0 until sheet.rows).filter { it !in toDelete }
            if (keep.isEmpty()) return SmartCommandResult(sheet, "Cannot delete every row.", false)
            return SmartCommandResult(filterRows(sheet, keep), "Deleted ${toDelete.size} row(s).", true)
        }
        return SmartCommandResult(sheet, "Specify row or column to delete.", false)
    }

    private fun resolveKeepColumns(
        cmd: String,
        lower: String,
        sheet: SheetData,
        selection: MergedRange?
    ): List<Int> {
        // Check explicit count phrases like "these two columns", "first 2 columns", "last 2 cols"
        val countWord = parseSmallCount(lower)
        if ((lower.contains("these") || lower.contains("selected") || lower.contains("this")) && selection != null) {
            val selCols = (selection.startCol..selection.endCol).toList()
            if (selCols.size > 1 || countWord == null || countWord == 1) {
                return selCols
            }
            // User selected a starting column and asked for "these two columns" -> take countWord columns starting at selection.startCol
            return (selection.startCol until min(sheet.cols, selection.startCol + countWord)).toList()
        }

        val explicit = extractColumnIndices(cmd, sheet, null)
        if (explicit.isNotEmpty()) return explicit

        if (countWord != null) {
            val n = countWord.coerceIn(1, sheet.cols)
            return if (lower.contains("last")) {
                ((sheet.cols - n) until sheet.cols).toList()
            } else {
                (0 until n).toList()
            }
        }
        return emptyList()
    }

    private fun resolveKeepRows(
        cmd: String,
        lower: String,
        sheet: SheetData,
        selection: MergedRange?
    ): List<Int> {
        val countWord = parseSmallCount(lower)
        if ((lower.contains("these") || lower.contains("selected") || lower.contains("this")) && selection != null) {
            val selRows = (selection.startRow..selection.endRow).toList()
            if (selRows.size > 1 || countWord == null || countWord == 1) {
                return selRows
            }
            return (selection.startRow until min(sheet.rows, selection.startRow + countWord)).toList()
        }

        val explicit = extractRowIndices(cmd, lower, sheet, null)
        if (explicit.isNotEmpty()) return explicit

        if (countWord != null) {
            val n = countWord.coerceIn(1, sheet.rows)
            return if (lower.contains("last")) {
                ((sheet.rows - n) until sheet.rows).toList()
            } else {
                (0 until n).toList()
            }
        }
        return emptyList()
    }

    private fun hasExplicitHeaderMentions(cmd: String, sheet: SheetData): Boolean {
        val lower = cmd.lowercase(Locale.ENGLISH)
        for (c in 0 until sheet.cols) {
            val h = sheet.cellAt(0, c).rawText.trim().lowercase(Locale.ENGLISH)
            if (h.length >= 2 && lower.contains(h)) return true
        }
        return false
    }

    private fun extractColumnIndices(
        cmd: String,
        sheet: SheetData,
        selection: MergedRange?
    ): List<Int> {
        val result = linkedSetOf<Int>()
        val lower = cmd.lowercase(Locale.ENGLISH)

        // 1. Match header names from Row 0 (longest first so "Ticket Number" matches before "Ticket")
        val headers = (0 until sheet.cols)
            .map { c -> c to sheet.cellAt(0, c).rawText.trim() }
            .filter { (_, h) -> h.length >= 2 }
            .sortedByDescending { it.second.length }

        for ((c, h) in headers) {
            if (lower.contains(h.lowercase(Locale.ENGLISH))) {
                result.add(c)
            }
        }

        // 2. Match ranges like "A-C", "A to C", "1 to 2" after col keyword
        Regex("""\b([A-Z]{1,2})\s*(?:-|to)\s*([A-Z]{1,2})\b""", RegexOption.IGNORE_CASE)
            .findAll(cmd)
            .forEach { m ->
                val c1 = columnLetterToIndex(m.groupValues[1])
                val c2 = columnLetterToIndex(m.groupValues[2])
                if (c1 in 0 until sheet.cols && c2 in 0 until sheet.cols) {
                    for (c in min(c1, c2)..max(c1, c2)) result.add(c)
                }
            }

        // 3. Match standalone column letters (A, B, C...) when uppercase OR preceded by "col/column/and/,"
        Regex("""(?:columns?|cols?)\s+([A-Za-z0-9,\s&]+?)(?:\s+only|\s+desc|\s+asc|$)""", RegexOption.IGNORE_CASE)
            .find(cmd)
            ?.let { m ->
                val segment = m.groupValues[1]
                Regex("""\b([A-Za-z]{1,2}|\d{1,2})\b""").findAll(segment).forEach { tok ->
                    val token = tok.groupValues[1]
                    if (token.equals("and", true) || token.equals("to", true)) return@forEach
                    val num = token.toIntOrNull()
                    if (num != null && num in 1..sheet.cols) {
                        result.add(num - 1)
                    } else if (token.all { it.isLetter() }) {
                        val idx = columnLetterToIndex(token)
                        if (idx in 0 until sheet.cols) result.add(idx)
                    }
                }
            }

        // 4. Match uppercase standalone column letters anywhere (e.g., "by A", "A and B", "sort B")
        Regex("""\b([A-Z]{1,2})\b""").findAll(cmd).forEach { m ->
            val idx = columnLetterToIndex(m.groupValues[1])
            if (idx in 0 until sheet.cols) result.add(idx)
        }

        if (result.isEmpty() && (lower.contains("these") || lower.contains("selected") || lower.contains("this")) && selection != null) {
            for (c in selection.startCol..selection.endCol) result.add(c)
        }

        return result.toList().sorted()
    }

    private fun extractRowIndices(
        cmd: String,
        lower: String,
        sheet: SheetData,
        selection: MergedRange?
    ): List<Int> {
        val result = linkedSetOf<Int>()

        Regex("""rows?\s*(\d+)\s*(?:-|to)\s*(\d+)""", RegexOption.IGNORE_CASE)
            .findAll(cmd)
            .forEach { m ->
                val r1 = (m.groupValues[1].toIntOrNull() ?: 1) - 1
                val r2 = (m.groupValues[2].toIntOrNull() ?: 1) - 1
                for (r in min(r1, r2)..max(r1, r2)) {
                    if (r in 0 until sheet.rows) result.add(r)
                }
            }

        Regex("""(?:rows?)\s+([0-9,\s&and]+?)(?:\s+only|$)""", RegexOption.IGNORE_CASE)
            .find(cmd)
            ?.let { m ->
                Regex("""\b(\d+)\b""").findAll(m.groupValues[1]).forEach { numMatch ->
                    val r = (numMatch.groupValues[1].toIntOrNull() ?: 0) - 1
                    if (r in 0 until sheet.rows) result.add(r)
                }
            }

        if (result.isEmpty() && (lower.contains("these") || lower.contains("selected") || lower.contains("this")) && selection != null) {
            for (r in selection.startRow..selection.endRow) result.add(r)
        }

        return result.toList().sorted()
    }

    private fun parseSmallCount(lower: String): Int? {
        Regex("""\b(\d+)\b""").find(lower)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return when {
            lower.contains("two") -> 2
            lower.contains("three") -> 3
            lower.contains("four") -> 4
            lower.contains("five") -> 5
            lower.contains("six") -> 6
            lower.contains("one") -> 1
            else -> null
        }
    }

    private fun columnLetterToIndex(letters: String): Int {
        val upper = letters.trim().uppercase(Locale.ENGLISH)
        if (upper.isEmpty() || !upper.all { it in 'A'..'Z' }) return -1
        var idx = 0
        for (ch in upper) {
            idx = idx * 26 + (ch - 'A' + 1)
        }
        return idx - 1
    }

    fun filterColumns(sheet: SheetData, keepCols: List<Int>): SheetData {
        val colMap = keepCols.withIndex().associate { (newC, oldC) -> oldC to newC }
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            val newC = colMap[addr.col] ?: continue
            nextCells[SheetData.cellKey(addr.row, newC)] = cell
        }
        val nextWidths = keepCols.withIndex().associate { (newC, oldC) -> newC to sheet.widthDp(oldC) }
        val nextHeaders = HashMap<Int, String>()
        keepCols.forEachIndexed { newC, oldC ->
            sheet.columnHeaders[oldC]?.let { nextHeaders[newC] = it }
        }
        val nextMerges = sheet.mergedRegions.mapNotNull { m ->
            val mapped = (m.startCol..m.endCol).mapNotNull { colMap[it] }
            if (mapped.isEmpty()) null
            else MergedRange(m.startRow, mapped.min(), m.endRow, mapped.max())
        }.filter { it.rowSpan > 1 || it.colSpan > 1 }

        return sheet.copy(
            cols = keepCols.size.coerceAtLeast(1),
            cells = nextCells,
            columnWidths = nextWidths,
            columnHeaders = nextHeaders,
            mergedRegions = nextMerges
        )
    }

    fun filterRows(sheet: SheetData, keepRows: List<Int>): SheetData {
        val rowMap = keepRows.withIndex().associate { (newR, oldR) -> oldR to newR }
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            val newR = rowMap[addr.row] ?: continue
            nextCells[SheetData.cellKey(newR, addr.col)] = cell
        }
        val nextMerges = sheet.mergedRegions.mapNotNull { m ->
            val mapped = (m.startRow..m.endRow).mapNotNull { rowMap[it] }
            if (mapped.isEmpty()) null
            else MergedRange(mapped.min(), m.startCol, mapped.max(), m.endCol)
        }.filter { it.rowSpan > 1 || it.colSpan > 1 }

        val keptHeaderCount = keepRows.count { it < sheet.headerRowCount }
        return sheet.copy(
            rows = keepRows.size.coerceAtLeast(1),
            cells = nextCells,
            mergedRegions = nextMerges,
            headerRowCount = keptHeaderCount
        )
    }

    private fun sortDataRows(sheet: SheetData, col: Int, descending: Boolean): SmartCommandResult {
        val startRow = sheet.headerRowCount.coerceIn(0, sheet.rows)
        if (sheet.rows - startRow <= 1) {
            return SmartCommandResult(sheet, "Not enough data rows to sort.", false)
        }
        val dataIndices = (startRow until sheet.rows).toList()
        val sortedData = dataIndices.sortedWith { r1, r2 ->
            val t1 = sheet.cellAt(r1, col).rawText.trim()
            val t2 = sheet.cellAt(r2, col).rawText.trim()
            val n1 = ValueClassifier.parseNumericValue(t1)
            val n2 = ValueClassifier.parseNumericValue(t2)
            val cmp = if (n1 != null && n2 != null) n1.compareTo(n2) else t1.compareTo(t2, ignoreCase = true)
            if (descending) -cmp else cmp
        }
        val order = (0 until startRow).toList() + sortedData
        return SmartCommandResult(
            filterRows(sheet, order),
            "Sorted rows by column ${sheet.headerLabel(col)} (${if (descending) "Z→A" else "A→Z"}).",
            true
        )
    }

    private fun mergeColumns(sheet: SheetData, c1: Int, c2: Int): SmartCommandResult {
        if (c1 == c2 || c1 !in 0 until sheet.cols || c2 !in 0 until sheet.cols) {
            return SmartCommandResult(sheet, "Pick two distinct columns to merge.", false)
        }
        val first = min(c1, c2)
        val second = max(c1, c2)
        var updated = sheet
        for (r in 0 until sheet.rows) {
            val left = sheet.cellAt(r, first).rawText.trim()
            val right = sheet.cellAt(r, second).rawText.trim()
            val combined = listOf(left, right).filter { it.isNotEmpty() }.joinToString(" ")
            updated = SheetEditorOperations.updateCellText(updated, r, first, combined)
        }
        updated = SheetEditorOperations.deleteColumn(updated, second)
        return SmartCommandResult(
            updated,
            "Merged column ${sheet.headerLabel(second)} into ${sheet.headerLabel(first)}.",
            true
        )
    }

    private fun trimAllCellSpaces(sheet: SheetData): SmartCommandResult {
        val nextCells = sheet.cells.toMutableMap()
        var changed = 0
        for ((key, cell) in sheet.cells) {
            val cleaned = cell.rawText.trim().replace(Regex("""\s+"""), " ")
            if (cleaned != cell.rawText) {
                nextCells[key] = cell.copy(rawText = cleaned, dataType = ValueClassifier.classify(cleaned))
                changed++
            }
        }
        return if (changed == 0) {
            SmartCommandResult(sheet, "No extra spaces found.", false)
        } else {
            SmartCommandResult(sheet.copy(cells = nextCells), "Trimmed extra spaces in $changed cell(s).", true)
        }
    }

    private fun transformCase(sheet: SheetData, cols: List<Int>, lowerCmd: String): SmartCommandResult {
        val colSet = cols.toSet()
        val nextCells = sheet.cells.toMutableMap()
        var changed = 0
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            if (addr.col !in colSet || cell.rawText.isBlank()) continue
            val transformed = when {
                lowerCmd.contains("uppercase") -> cell.rawText.uppercase(Locale.getDefault())
                lowerCmd.contains("lowercase") -> cell.rawText.lowercase(Locale.getDefault())
                else -> cell.rawText.lowercase(Locale.getDefault()).split(" ")
                    .joinToString(" ") { w -> w.replaceFirstChar { ch -> ch.titlecase(Locale.getDefault()) } }
            }
            if (transformed != cell.rawText) {
                nextCells[key] = cell.copy(rawText = transformed)
                changed++
            }
        }
        return SmartCommandResult(sheet.copy(cells = nextCells), "Updated text casing in $changed cell(s).", changed > 0)
    }
}

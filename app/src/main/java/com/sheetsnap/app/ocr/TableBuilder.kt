package com.sheetsnap.app.ocr

import android.graphics.Rect
import com.sheetsnap.app.model.CellData
import com.sheetsnap.app.model.CellDataType
import com.sheetsnap.app.model.CellStyle
import com.sheetsnap.app.model.DetectedTableRegion
import com.sheetsnap.app.model.MergedRange
import com.sheetsnap.app.model.NormalizedRect
import com.sheetsnap.app.model.OcrToken
import com.sheetsnap.app.model.SheetData
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Combines detected table grids (or spatial layout when borderless/partial-border) with OCR
 * tokens to build structured [SheetData] tables with reading order, validated merged cells,
 * empty cells, header styling, data type inference, and OCR confidence indicators.
 */
object TableBuilder {

    fun buildSheets(
        regions: List<DetectedTableRegion>,
        tokens: List<OcrToken>,
        imageWidth: Int,
        imageHeight: Int,
        confidenceThreshold: Float,
        blurScore: Float
    ): List<SheetData> {
        if (tokens.isEmpty() && regions.isEmpty()) {
            return listOf(createEmptySheet("Sheet 1"))
        }

        val sheets = mutableListOf<SheetData>()
        var sheetCounter = 1

        if (regions.size == 1 && !regions[0].hasExplicitBorders) {
            val borderlessTables = splitBorderlessTablesIfStacked(tokens, imageWidth, imageHeight)
            for ((bounds, tableTokens) in borderlessTables) {
                val sheet = buildBorderlessSheet(
                    name = "Sheet $sheetCounter",
                    tokens = tableTokens,
                    bounds = bounds,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    confidenceThreshold = confidenceThreshold,
                    blurScore = blurScore
                )
                sheets.add(sheet)
                sheetCounter++
            }
            return sheets.ifEmpty { listOf(createEmptySheet("Sheet 1")) }
        }

        val assignedTokens = HashSet<Int>()
        for (region in regions) {
            val regionTokens = mutableListOf<OcrToken>()
            tokens.forEachIndexed { idx, token ->
                val cx = token.boundingBox.centerX()
                val cy = token.boundingBox.centerY()
                val expanded = Rect(
                    region.boundingBox.left - 8,
                    region.boundingBox.top - 8,
                    region.boundingBox.right + 8,
                    region.boundingBox.bottom + 8
                )
                if (expanded.contains(cx, cy)) {
                    regionTokens.add(token)
                    assignedTokens.add(idx)
                }
            }

            if (region.hasExplicitBorders && region.gridRowYs.size >= 2 && region.gridColXs.size >= 2) {
                val refinedRegion = refineGridWithOcrGeometry(region, regionTokens, imageWidth)
                val bordered = buildBorderedSheet(
                    name = "Sheet $sheetCounter",
                    region = refinedRegion,
                    tokens = regionTokens,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    confidenceThreshold = confidenceThreshold,
                    blurScore = blurScore
                )
                val sheet = if (bordered.cols == 1 && regionTokens.size >= 4) {
                    val alt = buildBorderlessSheet(
                        name = "Sheet $sheetCounter",
                        tokens = regionTokens,
                        bounds = region.boundingBox,
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        confidenceThreshold = confidenceThreshold,
                        blurScore = blurScore
                    )
                    if (alt.cols > 1) alt else bordered
                } else {
                    bordered
                }
                val trimmed = trimEmptyOuterColumns(sheet)
                if (trimmed.rows > 0 && trimmed.cols > 0) {
                    sheets.add(trimmed)
                    sheetCounter++
                }
            } else if (regionTokens.isNotEmpty()) {
                val sheet = buildBorderlessSheet(
                    name = "Sheet $sheetCounter",
                    tokens = regionTokens,
                    bounds = region.boundingBox,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    confidenceThreshold = confidenceThreshold,
                    blurScore = blurScore
                )
                sheets.add(trimEmptyOuterColumns(sheet))
                sheetCounter++
            }
        }

        val leftover = tokens.filterIndexed { idx, _ -> idx !in assignedTokens }
        if (leftover.size >= 4 && sheets.isNotEmpty()) {
            val minL = leftover.minOf { it.boundingBox.left }
            val minT = leftover.minOf { it.boundingBox.top }
            val maxR = leftover.maxOf { it.boundingBox.right }
            val maxB = leftover.maxOf { it.boundingBox.bottom }
            sheets.add(
                trimEmptyOuterColumns(
                    buildBorderlessSheet(
                        name = "Sheet $sheetCounter",
                        tokens = leftover,
                        bounds = Rect(minL, minT, maxR, maxB),
                        imageWidth = imageWidth,
                        imageHeight = imageHeight,
                        confidenceThreshold = confidenceThreshold,
                        blurScore = blurScore
                    )
                )
            )
        }

        return sheets.ifEmpty { listOf(createEmptySheet("Sheet 1")) }
    }

    /**
     * Cross-checks OpenCV grid lines against OCR token geometry:
     * 1. Drops phantom vertical lines (moiré/streaks) that cut straight through word tokens.
     * 2. Subdivides missed horizontal rows when multiple distinct OCR text lines fall into one grid band.
     * 3. Subdivides wide single-column bands via perspective-rectified X-gutters.
     * 4. Clears invalid merges if grid lines were refined.
     */
    private fun refineGridWithOcrGeometry(
        region: DetectedTableRegion,
        tokens: List<OcrToken>,
        imageWidth: Int
    ): DetectedTableRegion {
        if (tokens.isEmpty() || region.gridRowYs.size < 2 || region.gridColXs.size < 2) {
            return region
        }
        val medianH = median(tokens.map { it.boundingBox.height().toFloat() }).coerceAtLeast(12f)

        // 1. Prune internal vertical lines that slice straight through multiple OCR words
        val prunedColXs = mutableListOf(region.gridColXs.first())
        var gridModified = false
        for (i in 1 until region.gridColXs.size - 1) {
            val x = region.gridColXs[i]
            val nearTokens = tokens.filter { it.boundingBox.left < x + 6f && it.boundingBox.right > x - 6f }
            val slicingTokens = nearTokens.count { t ->
                val margin = min(6f, t.boundingBox.width() * 0.2f)
                t.boundingBox.left < x - margin && t.boundingBox.right > x + margin
            }
            if (nearTokens.isNotEmpty() && slicingTokens.toFloat() / nearTokens.size > 0.25f) {
                gridModified = true
            } else {
                prunedColXs.add(x)
            }
        }
        prunedColXs.add(region.gridColXs.last())

        // 2. Subdivide wide column bands if internal vertical borders were missed
        val finalColXs = mutableListOf(prunedColXs.first())
        if (prunedColXs.size - 1 <= 2) {
            for (c in 0 until prunedColXs.size - 1) {
                val leftBound = prunedColXs[c]
                val rightBound = prunedColXs[c + 1]
                val bandTokens = tokens.filter {
                    val cx = it.boundingBox.centerX().toFloat()
                    cx in leftBound..rightBound
                }
                if (bandTokens.isNotEmpty()) {
                    val rows = clusterIntoRows(bandTokens, medianH)
                    val rowPhrases = rectifyPhraseXForPerspectiveSlant(
                        rows.map { groupRowTokensIntoPhrases(it, medianH) },
                        medianH,
                        imageWidth
                    )
                    val subCols = discoverColumnsViaGutters(
                        rowPhrases = rowPhrases,
                        medianH = medianH,
                        minX = leftBound.toInt(),
                        maxX = rightBound.toInt().coerceAtLeast(imageWidth.coerceAtLeast(1))
                    )
                    if (subCols.size > 1) {
                        gridModified = true
                        for (i in 0 until subCols.size - 1) {
                            val splitX = (subCols[i].second + subCols[i + 1].first) / 2f
                            if (splitX > finalColXs.last() + 8f && splitX < rightBound - 8f) {
                                finalColXs.add(splitX)
                            }
                        }
                    }
                }
                finalColXs.add(rightBound)
            }
        } else {
            finalColXs.clear()
            finalColXs.addAll(prunedColXs)
        }

        // 3. Subdivide horizontal grid bands that accidentally contain multiple OCR text rows
        val finalRowYs = mutableListOf(region.gridRowYs.first())
        for (r in 0 until region.gridRowYs.size - 1) {
            val yTop = region.gridRowYs[r]
            val yBot = region.gridRowYs[r + 1]
            val bandTokens = tokens.filter {
                val cy = it.boundingBox.centerY().toFloat()
                cy in yTop..yBot
            }
            val ocrRows = if (bandTokens.size >= 2) clusterIntoRows(bandTokens, medianH) else emptyList()
            if (ocrRows.size > 1) {
                gridModified = true
                for (i in 0 until ocrRows.size - 1) {
                    val botCur = ocrRows[i].maxOf { it.boundingBox.bottom }.toFloat()
                    val topNext = ocrRows[i + 1].minOf { it.boundingBox.top }.toFloat()
                    val splitY = (botCur + topNext) / 2f
                    if (splitY > finalRowYs.last() + 6f && splitY < yBot - 6f) {
                        finalRowYs.add(splitY)
                    }
                }
            }
            finalRowYs.add(yBot)
        }

        // 4. Filter out invalid merged ranges against actual OCR token layout
        val validatedMerges = if (gridModified) {
            emptyList()
        } else {
            validateMergedRanges(region, tokens)
        }

        return region.copy(
            gridRowYs = finalRowYs,
            gridColXs = finalColXs,
            mergedRanges = validatedMerges
        )
    }

    /**
     * Rejects false-positive merges produced by faint gridlines:
     * - Rejects vertical merges when consecutive rows inside the merge each hold distinct OCR text lines.
     * - Rejects horizontal merges when no token crosses the internal vertical divider and multiple columns hold distinct text.
     */
    private fun validateMergedRanges(
        region: DetectedTableRegion,
        tokens: List<OcrToken>
    ): List<MergedRange> {
        if (region.mergedRanges.isEmpty()) return emptyList()
        val medianH = median(tokens.map { it.boundingBox.height().toFloat() }).coerceAtLeast(12f)

        return region.mergedRanges.filter { m ->
            val yTop = region.gridRowYs[m.startRow]
            val yBot = region.gridRowYs[m.endRow + 1]
            val xLeft = region.gridColXs[m.startCol]
            val xRight = region.gridColXs[m.endCol + 1]

            val insideTokens = tokens.filter {
                val cx = it.boundingBox.centerX().toFloat()
                val cy = it.boundingBox.centerY().toFloat()
                cx in xLeft..xRight && cy in yTop..yBot
            }
            if (insideTokens.isEmpty()) return@filter false

            // Reject vertical merge if separate rows inside the range each hold their own text lines
            if (m.rowSpan > 1) {
                val populatedRows = (m.startRow..m.endRow).count { r ->
                    val rTop = region.gridRowYs[r]
                    val rBot = region.gridRowYs[r + 1]
                    insideTokens.any { it.boundingBox.centerY().toFloat() in rTop..rBot }
                }
                if (populatedRows > 1) return@filter false
            }

            // Reject horizontal merge unless at least one phrase/token actually straddles an inner divider
            if (m.colSpan > 1) {
                val straddlesDivider = (m.startCol + 1..m.endCol).any { cDiv ->
                    val divX = region.gridColXs[cDiv]
                    insideTokens.any { t -> t.boundingBox.left < divX - 4f && t.boundingBox.right > divX + 4f }
                }
                val nonEmptyCols = (m.startCol..m.endCol).count { c ->
                    val cL = region.gridColXs[c]
                    val cR = region.gridColXs[c + 1]
                    insideTokens.any { it.boundingBox.centerX().toFloat() in cL..cR }
                }
                if (!straddlesDivider && nonEmptyCols > 1) return@filter false
                // Also reject horizontal merges if only 1 column has narrow text (faint vertical border)
                if (!straddlesDivider && insideTokens.maxOf { it.boundingBox.width() } < medianH * 8f) {
                    return@filter false
                }
            }

            true
        }
    }

    private fun buildBorderedSheet(
        name: String,
        region: DetectedTableRegion,
        tokens: List<OcrToken>,
        imageWidth: Int,
        imageHeight: Int,
        confidenceThreshold: Float,
        blurScore: Float
    ): SheetData {
        val rowCount = region.gridRowYs.size - 1
        val colCount = region.gridColXs.size - 1
        val cellBuckets = HashMap<Pair<Int, Int>, MutableList<OcrToken>>()

        for (token in tokens) {
            val rowIdx = findBestBandIndex(token.boundingBox.top, token.boundingBox.bottom, region.gridRowYs)
            val colIdx = findBestBandIndex(token.boundingBox.left, token.boundingBox.right, region.gridColXs)
            if (rowIdx !in 0 until rowCount || colIdx !in 0 until colCount) continue

            val merge = region.mergedRanges.firstOrNull { it.contains(rowIdx, colIdx) }
            val targetRow = merge?.startRow ?: rowIdx
            val targetCol = merge?.startCol ?: colIdx
            cellBuckets.getOrPut(targetRow to targetCol) { mutableListOf() }.add(token)
        }

        val rawCells = HashMap<String, CellData>()
        for (r in 0 until rowCount) {
            for (c in 0 until colCount) {
                val merge = region.mergedRanges.firstOrNull { it.contains(r, c) }
                if (merge != null && !merge.isOrigin(r, c)) continue

                val bucket = cellBuckets[r to c].orEmpty()
                val text = joinTokensInReadingOrder(bucket)
                val normRect = if (imageWidth > 0 && imageHeight > 0) {
                    val endR = merge?.endRow ?: r
                    val endC = merge?.endCol ?: c
                    NormalizedRect(
                        left = (region.gridColXs[c] / imageWidth).coerceIn(0f, 1f),
                        top = (region.gridRowYs[r] / imageHeight).coerceIn(0f, 1f),
                        right = (region.gridColXs[endC + 1] / imageWidth).coerceIn(0f, 1f),
                        bottom = (region.gridRowYs[endR + 1] / imageHeight).coerceIn(0f, 1f)
                    )
                } else null

                val conf = aggregateConfidence(bucket, blurScore)
                val type = ValueClassifier.classify(text)
                val isUncertain = text.isNotBlank() && conf < confidenceThreshold
                rawCells[SheetData.cellKey(r, c)] = CellData(
                    rawText = text,
                    dataType = type,
                    confidence = conf,
                    isUncertain = isUncertain,
                    isHeader = false,
                    style = CellStyle(
                        alignment = ValueClassifier.defaultAlignmentFor(type, isHeader = false)
                    ),
                    normalizedRect = normRect
                )
            }
        }

        val headerRows = detectHeaderRowCount(rawCells, rowCount, colCount, region.mergedRanges)
        val styledCells = applyHeaderStyling(rawCells, headerRows, colCount)
        val colWidths = estimateColumnWidths(styledCells, rowCount, colCount)

        return SheetData(
            id = UUID.randomUUID().toString(),
            name = name,
            rows = rowCount.coerceAtLeast(1),
            cols = colCount.coerceAtLeast(1),
            cells = styledCells,
            mergedRegions = region.mergedRanges,
            columnWidths = colWidths,
            headerRowCount = headerRows,
            tableBoundsNormalized = if (imageWidth > 0 && imageHeight > 0) {
                NormalizedRect(
                    left = region.boundingBox.left.toFloat() / imageWidth,
                    top = region.boundingBox.top.toFloat() / imageHeight,
                    right = region.boundingBox.right.toFloat() / imageWidth,
                    bottom = region.boundingBox.bottom.toFloat() / imageHeight
                )
            } else null
        )
    }

    private fun buildBorderlessSheet(
        name: String,
        tokens: List<OcrToken>,
        bounds: Rect,
        imageWidth: Int,
        imageHeight: Int,
        confidenceThreshold: Float,
        blurScore: Float
    ): SheetData {
        if (tokens.isEmpty()) return createEmptySheet(name)

        val medianH = median(tokens.map { it.boundingBox.height().toFloat() }).coerceAtLeast(12f)
        val rows = clusterIntoRows(tokens, medianH)
        if (rows.isEmpty()) return createEmptySheet(name)

        val rowPhrases = rows.map { rowTokens -> groupRowTokensIntoPhrases(rowTokens, medianH) }
        val rectifiedRowPhrases = rectifyPhraseXForPerspectiveSlant(rowPhrases, medianH, imageWidth)
        val colIntervals = discoverColumnsViaGutters(
            rowPhrases = rectifiedRowPhrases,
            medianH = medianH,
            minX = bounds.left,
            maxX = bounds.right.coerceAtLeast(imageWidth.coerceAtLeast(1))
        )
        val colCount = colIntervals.size.coerceAtLeast(1)
        val rowCount = rectifiedRowPhrases.size.coerceAtLeast(1)

        val rawCells = HashMap<String, CellData>()
        for (r in 0 until rowCount) {
            val phrases = rectifiedRowPhrases[r]
            val buckets = Array(colCount) { mutableListOf<PhraseGroup>() }
            for (phrase in phrases) {
                val centerX = (phrase.alignedLeft + phrase.alignedRight) / 2f
                val bestCol = colIntervals.indices.minByOrNull { c ->
                    val (cLeft, cRight) = colIntervals[c]
                    if (centerX >= cLeft && centerX <= cRight) 0f
                    else min(abs(centerX - cLeft), abs(centerX - cRight))
                } ?: 0
                buckets[bestCol].add(phrase)
            }

            for (c in 0 until colCount) {
                val cellPhrases = buckets[c].sortedBy { it.rect.left }
                val text = cellPhrases.joinToString(" ") { it.text }.trim()
                val cellTokens = cellPhrases.flatMap { it.tokens }
                val conf = aggregateConfidence(cellTokens, blurScore)
                val type = ValueClassifier.classify(text)
                val isUncertain = text.isNotBlank() && conf < confidenceThreshold

                val normRect = if (cellPhrases.isNotEmpty() && imageWidth > 0 && imageHeight > 0) {
                    NormalizedRect(
                        left = cellPhrases.minOf { it.rect.left }.toFloat() / imageWidth,
                        top = cellPhrases.minOf { it.rect.top }.toFloat() / imageHeight,
                        right = cellPhrases.maxOf { it.rect.right }.toFloat() / imageWidth,
                        bottom = cellPhrases.maxOf { it.rect.bottom }.toFloat() / imageHeight
                    )
                } else null

                rawCells[SheetData.cellKey(r, c)] = CellData(
                    rawText = text,
                    dataType = type,
                    confidence = conf,
                    isUncertain = isUncertain,
                    isHeader = false,
                    style = CellStyle(
                        alignment = ValueClassifier.defaultAlignmentFor(type, isHeader = false)
                    ),
                    normalizedRect = normRect
                )
            }
        }

        val headerRows = detectHeaderRowCount(rawCells, rowCount, colCount, emptyList())
        val styledCells = applyHeaderStyling(rawCells, headerRows, colCount)
        val colWidths = estimateColumnWidths(styledCells, rowCount, colCount)

        return SheetData(
            id = UUID.randomUUID().toString(),
            name = name,
            rows = rowCount,
            cols = colCount,
            cells = styledCells,
            mergedRegions = emptyList(),
            columnWidths = colWidths,
            headerRowCount = headerRows,
            tableBoundsNormalized = if (imageWidth > 0 && imageHeight > 0) {
                NormalizedRect(
                    left = (bounds.left.toFloat() / imageWidth).coerceIn(0f, 1f),
                    top = (bounds.top.toFloat() / imageHeight).coerceIn(0f, 1f),
                    right = (bounds.right.toFloat() / imageWidth).coerceIn(0f, 1f),
                    bottom = (bounds.bottom.toFloat() / imageHeight).coerceIn(0f, 1f)
                )
            } else null
        )
    }

    private fun trimEmptyOuterColumns(sheet: SheetData): SheetData {
        if (sheet.cols <= 1 || sheet.mergedRegions.isNotEmpty()) return sheet
        var firstNonEmptyCol = 0
        while (firstNonEmptyCol < sheet.cols - 1) {
            val hasText = (0 until sheet.rows).any { r -> sheet.cellAt(r, firstNonEmptyCol).rawText.isNotBlank() }
            if (hasText) break
            firstNonEmptyCol++
        }
        var lastNonEmptyCol = sheet.cols - 1
        while (lastNonEmptyCol > firstNonEmptyCol) {
            val hasText = (0 until sheet.rows).any { r -> sheet.cellAt(r, lastNonEmptyCol).rawText.isNotBlank() }
            if (hasText) break
            lastNonEmptyCol--
        }
        if (firstNonEmptyCol == 0 && lastNonEmptyCol == sheet.cols - 1) return sheet

        val newCols = (lastNonEmptyCol - firstNonEmptyCol + 1).coerceAtLeast(1)
        val nextCells = HashMap<String, CellData>()
        for ((key, cell) in sheet.cells) {
            val addr = SheetData.parseCellKey(key) ?: continue
            if (addr.col in firstNonEmptyCol..lastNonEmptyCol) {
                nextCells[SheetData.cellKey(addr.row, addr.col - firstNonEmptyCol)] = cell
            }
        }
        val nextWidths = HashMap<Int, Float>()
        for (c in firstNonEmptyCol..lastNonEmptyCol) {
            nextWidths[c - firstNonEmptyCol] = sheet.widthDp(c)
        }
        return sheet.copy(
            cols = newCols,
            cells = nextCells,
            columnWidths = nextWidths
        )
    }

    private fun discoverColumnsViaGutters(
        rowPhrases: List<List<PhraseGroup>>,
        medianH: Float,
        minX: Int,
        maxX: Int
    ): List<Pair<Float, Float>> {
        val allPhrases = rowPhrases.flatten()
        if (allPhrases.isEmpty()) return listOf(minX.toFloat() to maxX.toFloat())

        val startX = min(minX, allPhrases.minOf { it.alignedLeft.toInt() })
        val endX = max(maxX, allPhrases.maxOf { it.alignedRight.toInt() })
        val width = (endX - startX + 1).coerceAtLeast(1)
        val occupancy = IntArray(width)

        val nonEmptyRows = rowPhrases.count { it.isNotEmpty() }
        for (row in rowPhrases) {
            val rowSeen = BooleanArray(width)
            for (phrase in row) {
                val span = phrase.alignedRight - phrase.alignedLeft
                if (nonEmptyRows >= 4 && span > width * 0.72f) continue
                val l = (phrase.alignedLeft.toInt() - startX + 2).coerceIn(0, width - 1)
                val r = (phrase.alignedRight.toInt() - startX - 2).coerceIn(l, width - 1)
                for (x in l..r) {
                    if (!rowSeen[x]) {
                        occupancy[x]++
                        rowSeen[x] = true
                    }
                }
            }
        }

        val maxBridgeRows = (nonEmptyRows * 0.12f).toInt().coerceIn(0, 2)
        val minGutterWidth = max(5, (medianH * 0.35f).toInt())

        val rawBands = mutableListOf<Pair<Int, Int>>()
        var inBand = false
        var bandStart = 0
        var zeroRun = 0

        for (x in 0 until width) {
            val occupied = occupancy[x] > maxBridgeRows
            if (occupied) {
                if (!inBand) {
                    inBand = true
                    bandStart = x
                }
                zeroRun = 0
            } else if (inBand) {
                zeroRun++
                if (zeroRun >= minGutterWidth) {
                    rawBands.add(bandStart to (x - zeroRun))
                    inBand = false
                    zeroRun = 0
                }
            }
        }
        if (inBand) {
            rawBands.add(bandStart to (width - 1 - zeroRun))
        }

        if (rawBands.isEmpty()) {
            return clusterColumnIntervalsFallback(allPhrases, medianH)
        }

        val validBands = rawBands.filter { (b0, b1) -> (b1 - b0) >= 4 }
            .map { (b0, b1) -> (b0 + startX).toFloat() to (b1 + startX).toFloat() }

        return validBands.ifEmpty { clusterColumnIntervalsFallback(allPhrases, medianH) }
    }

    private fun clusterColumnIntervalsFallback(
        phrases: List<PhraseGroup>,
        medianH: Float
    ): List<Pair<Float, Float>> {
        if (phrases.isEmpty()) return listOf(0f to 100f)
        val sorted = phrases.sortedBy { it.rect.left }
        val intervals = mutableListOf<Pair<Float, Float>>()
        var curStart = sorted[0].rect.left.toFloat()
        var curEnd = sorted[0].rect.right.toFloat()
        val mergeTolerance = medianH * 0.25f

        for (i in 1 until sorted.size) {
            val p = sorted[i]
            val pL = p.rect.left.toFloat()
            val pR = p.rect.right.toFloat()
            if (pL <= curEnd - mergeTolerance) {
                curEnd = max(curEnd, pR)
            } else {
                intervals.add(curStart to curEnd)
                curStart = pL
                curEnd = pR
            }
        }
        intervals.add(curStart to curEnd)
        return intervals
    }

    private fun splitBorderlessTablesIfStacked(
        tokens: List<OcrToken>,
        imageWidth: Int,
        imageHeight: Int
    ): List<Pair<Rect, List<OcrToken>>> {
        if (tokens.isEmpty()) return emptyList()
        val medianH = median(tokens.map { it.boundingBox.height().toFloat() }).coerceAtLeast(12f)
        val rows = clusterIntoRows(tokens, medianH)
        if (rows.size <= 3) {
            val bounds = boundingBoxOf(tokens, imageWidth, imageHeight)
            return listOf(bounds to tokens)
        }

        val rowTops = rows.map { r -> r.minOf { it.boundingBox.top } }
        val rowBottoms = rows.map { r -> r.maxOf { it.boundingBox.bottom } }
        val gaps = (1 until rows.size).map { i -> (rowTops[i] - rowBottoms[i - 1]).toFloat() }
        val medianGap = median(gaps).coerceAtLeast(medianH * 0.4f)

        val groups = mutableListOf<MutableList<OcrToken>>()
        groups.add(rows[0].toMutableList())

        for (i in 1 until rows.size) {
            val gap = (rowTops[i] - rowBottoms[i - 1]).toFloat()
            if (gap > max(medianGap * 3.8f, medianH * 3.2f) && groups.last().size >= 3) {
                groups.add(rows[i].toMutableList())
            } else {
                groups.last().addAll(rows[i])
            }
        }

        return groups.map { grp -> boundingBoxOf(grp, imageWidth, imageHeight) to grp }
    }

    private fun boundingBoxOf(tokens: List<OcrToken>, maxW: Int, maxH: Int): Rect {
        if (tokens.isEmpty()) return Rect(0, 0, maxW, maxH)
        return Rect(
            tokens.minOf { it.boundingBox.left },
            tokens.minOf { it.boundingBox.top },
            tokens.maxOf { it.boundingBox.right },
            tokens.maxOf { it.boundingBox.bottom }
        )
    }

    private fun findBestBandIndex(start: Int, end: Int, boundaries: List<Float>): Int {
        val center = (start + end) / 2f
        var bestIdx = -1
        var bestOverlap = -1f
        for (i in 0 until boundaries.size - 1) {
            val b0 = boundaries[i]
            val b1 = boundaries[i + 1]
            if (center >= b0 && center <= b1) return i
            val overlap = min(end.toFloat(), b1) - max(start.toFloat(), b0)
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun joinTokensInReadingOrder(tokens: List<OcrToken>): String {
        if (tokens.isEmpty()) return ""
        if (tokens.size == 1) return tokens[0].text.trim()

        val medianH = median(tokens.map { it.boundingBox.height().toFloat() }).coerceAtLeast(10f)
        val lines = clusterIntoRows(tokens, medianH)
        return lines.joinToString("\n") { line ->
            line.sortedBy { it.boundingBox.left }
                .joinToString(" ") { it.text.trim() }
        }.trim()
    }

    private fun clusterIntoRows(tokens: List<OcrToken>, medianH: Float): List<List<OcrToken>> {
        val sorted = tokens.sortedBy { it.boundingBox.centerY() }
        val rows = mutableListOf<MutableList<OcrToken>>()
        val rowCenters = mutableListOf<Float>()

        for (token in sorted) {
            val cy = token.boundingBox.centerY().toFloat()
            val matchIdx = rowCenters.indexOfFirst { abs(it - cy) <= medianH * 0.55f }
            if (matchIdx >= 0) {
                rows[matchIdx].add(token)
                rowCenters[matchIdx] = rows[matchIdx].map { it.boundingBox.centerY() }.average().toFloat()
            } else {
                rows.add(mutableListOf(token))
                rowCenters.add(cy)
            }
        }
        return rows.map { it.sortedBy { t -> t.boundingBox.left } }
    }

    private data class PhraseGroup(
        val text: String,
        val rect: Rect,
        val tokens: List<OcrToken>,
        val alignedLeft: Float = rect.left.toFloat(),
        val alignedRight: Float = rect.right.toFloat()
    )

    private fun rectifyPhraseXForPerspectiveSlant(
        rowPhrases: List<List<PhraseGroup>>,
        medianH: Float,
        imageWidth: Int
    ): List<List<PhraseGroup>> {
        if (rowPhrases.size < 3) return rowPhrases

        val refY = rowPhrases.first().firstOrNull()?.rect?.centerY()?.toFloat() ?: 0f
        val leftSlopes = mutableListOf<Float>()
        val rightSlopes = mutableListOf<Float>()
        val midX = if (imageWidth > 0) imageWidth / 2f else {
            val flat = rowPhrases.flatten()
            if (flat.isEmpty()) 500f else (flat.minOf { it.rect.left } + flat.maxOf { it.rect.right }) / 2f
        }

        for (r in 0 until rowPhrases.size - 1) {
            val curRow = rowPhrases[r]
            val nextRow = rowPhrases[r + 1]
            if (curRow.isEmpty() || nextRow.isEmpty()) continue
            val y1 = curRow.map { it.rect.centerY() }.average().toFloat()
            val y2 = nextRow.map { it.rect.centerY() }.average().toFloat()
            val dy = y2 - y1
            if (dy < medianH * 0.5f || dy > medianH * 4.5f) continue

            for (p1 in curRow) {
                val bestNext = nextRow.minByOrNull { abs(it.rect.left - p1.rect.left) } ?: continue
                val dx = (bestNext.rect.left - p1.rect.left).toFloat()
                if (abs(dx) <= medianH * 1.4f) {
                    val slope = dx / dy
                    if (abs(slope) <= 0.40f) {
                        if (p1.rect.left < midX) leftSlopes.add(slope) else rightSlopes.add(slope)
                    }
                }
            }
        }

        val slopeL = if (leftSlopes.size >= 2) median(leftSlopes) else 0f
        val slopeR = if (rightSlopes.size >= 2) median(rightSlopes) else slopeL
        if (abs(slopeL) < 0.015f && abs(slopeR) < 0.015f) return rowPhrases

        val minAllX = rowPhrases.flatten().minOfOrNull { it.rect.left }?.toFloat() ?: 0f
        val maxAllX = rowPhrases.flatten().maxOfOrNull { it.rect.right }?.toFloat() ?: midX * 2f
        val spanX = (maxAllX - minAllX).coerceAtLeast(1f)

        return rowPhrases.map { row ->
            row.map { p ->
                val t = ((p.rect.left - minAllX) / spanX).coerceIn(0f, 1f)
                val slope = slopeL + (slopeR - slopeL) * t
                val shift = slope * (p.rect.centerY() - refY)
                p.copy(
                    alignedLeft = p.rect.left - shift,
                    alignedRight = p.rect.right - shift
                )
            }
        }
    }

    private fun groupRowTokensIntoPhrases(rowTokens: List<OcrToken>, medianH: Float): List<PhraseGroup> {
        if (rowTokens.isEmpty()) return emptyList()
        val sorted = rowTokens.sortedBy { it.boundingBox.left }
        val phrases = mutableListOf<PhraseGroup>()
        var current = mutableListOf(sorted[0])

        val wordGapThreshold = medianH * 0.65f
        for (i in 1 until sorted.size) {
            val prev = current.last()
            val cur = sorted[i]
            val gap = (cur.boundingBox.left - prev.boundingBox.right).toFloat()
            if (gap <= wordGapThreshold) {
                current.add(cur)
            } else {
                phrases.add(makePhrase(current))
                current = mutableListOf(cur)
            }
        }
        phrases.add(makePhrase(current))
        return phrases
    }

    private fun makePhrase(tokens: List<OcrToken>): PhraseGroup = PhraseGroup(
        text = tokens.joinToString(" ") { it.text.trim() },
        rect = Rect(
            tokens.minOf { it.boundingBox.left },
            tokens.minOf { it.boundingBox.top },
            tokens.maxOf { it.boundingBox.right },
            tokens.maxOf { it.boundingBox.bottom }
        ),
        tokens = tokens
    )

    private fun detectHeaderRowCount(
        cells: Map<String, CellData>,
        rows: Int,
        cols: Int,
        merges: List<MergedRange>
    ): Int {
        if (rows <= 1) return 0
        val row0Types = (0 until cols).mapNotNull { c ->
            cells[SheetData.cellKey(0, c)]?.dataType
        }.filter { it != CellDataType.EMPTY }

        if (row0Types.isEmpty()) return 0
        val row0MostlyText = row0Types.count { it == CellDataType.TEXT } >= (row0Types.size * 0.6f)
        if (!row0MostlyText) return 0

        val row0HasMerge = merges.any { it.startRow == 0 && it.colSpan > 1 }
        if (row0HasMerge && rows > 2) {
            val row1Types = (0 until cols).mapNotNull { c ->
                cells[SheetData.cellKey(1, c)]?.dataType
            }.filter { it != CellDataType.EMPTY }
            val row2Types = (0 until cols).mapNotNull { c ->
                cells[SheetData.cellKey(2, c)]?.dataType
            }.filter { it != CellDataType.EMPTY }
            val row1Text = row1Types.isNotEmpty() && row1Types.all { it == CellDataType.TEXT }
            val row2HasData = row2Types.any { it == CellDataType.NUMBER || it == CellDataType.CURRENCY || it == CellDataType.DATE }
            if (row1Text && row2HasData) return 2
        }
        return 1
    }

    private fun applyHeaderStyling(
        cells: Map<String, CellData>,
        headerRows: Int,
        cols: Int
    ): Map<String, CellData> {
        if (headerRows <= 0) return cells
        val mutable = cells.toMutableMap()
        for (r in 0 until headerRows) {
            for (c in 0 until cols) {
                val key = SheetData.cellKey(r, c)
                val cell = mutable[key] ?: continue
                mutable[key] = cell.copy(
                    isHeader = true,
                    style = cell.style.copy(
                        bold = true,
                        alignment = ValueClassifier.defaultAlignmentFor(cell.dataType, isHeader = true),
                        bgColorHex = "#E8F5E9"
                    )
                )
            }
        }
        return mutable
    }

    private fun estimateColumnWidths(
        cells: Map<String, CellData>,
        rows: Int,
        cols: Int
    ): Map<Int, Float> {
        val widths = HashMap<Int, Float>()
        for (c in 0 until cols) {
            var maxChars = 6
            for (r in 0 until rows) {
                val text = cells[SheetData.cellKey(r, c)]?.rawText ?: ""
                val longestLine = text.lines().maxOfOrNull { it.length } ?: 0
                maxChars = max(maxChars, longestLine)
            }
            val dp = (maxChars * 8.5f + 24f).coerceIn(84f, 240f)
            widths[c] = dp
        }
        return widths
    }

    private fun aggregateConfidence(tokens: List<OcrToken>, blurScore: Float): Float {
        if (tokens.isEmpty()) return 1.0f
        val minConf = tokens.minOf { it.confidence }
        val avgConf = tokens.map { it.confidence }.average().toFloat()
        var combined = 0.55f * minConf + 0.45f * avgConf
        if (blurScore < 42f) {
            combined *= 0.88f
        }
        return combined.coerceIn(0.05f, 1.0f)
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    fun createEmptySheet(name: String, rows: Int = 8, cols: Int = 5): SheetData {
        return SheetData(
            id = UUID.randomUUID().toString(),
            name = name,
            rows = rows,
            cols = cols,
            cells = emptyMap(),
            mergedRegions = emptyList(),
            columnWidths = (0 until cols).associateWith { 116f },
            headerRowCount = 1
        )
    }
}

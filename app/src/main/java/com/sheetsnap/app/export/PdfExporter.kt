package com.sheetsnap.app.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.sheetsnap.app.model.CellAlignment
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.WorkbookData
import java.io.OutputStream
import kotlin.math.max

/**
 * Renders a multi-sheet spreadsheet workbook to a paginated A4/Landscape PDF document
 * preserving column widths, merged cells, header shading, borders, and cell text formatting.
 */
object PdfExporter {

    private const val PAGE_WIDTH = 842 // A4 landscape @ 72dpi
    private const val PAGE_HEIGHT = 595
    private const val MARGIN = 32f

    fun export(
        workbookData: WorkbookData,
        outputStream: OutputStream,
        includeFormatting: Boolean = true
    ) {
        val pdf = PdfDocument()
        try {
            var pageNumber = 1
            for (sheet in workbookData.sheets) {
                pageNumber = renderSheetPages(pdf, workbookData.title, sheet, pageNumber, includeFormatting)
            }
            pdf.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdf.close()
        }
    }

    private fun renderSheetPages(
        pdf: PdfDocument,
        workbookTitle: String,
        sheet: SheetData,
        startPageNum: Int,
        includeFormatting: Boolean
    ): Int {
        var pageNum = startPageNum
        val contentWidth = PAGE_WIDTH - MARGIN * 2f

        val rawWidths = (0 until sheet.cols).map { sheet.widthDp(it) }
        val totalRaw = rawWidths.sum().coerceAtLeast(1f)
        val colWidths = rawWidths.map { (it / totalRaw) * contentWidth }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#107C41")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#BDBDBD")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val headerFillPaint = Paint().apply {
            color = Color.parseColor("#E8F5E9")
            style = Paint.Style.FILL
        }

        var rowIndex = 0
        while (rowIndex < sheet.rows || (rowIndex == 0 && sheet.rows == 0)) {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            canvas.drawText("$workbookTitle — ${sheet.name}", MARGIN, MARGIN + 10f, titlePaint)
            canvas.drawText("Page $pageNum  •  Generated offline by SheetSnap", MARGIN, MARGIN + 24f, subtitlePaint)

            var curY = MARGIN + 36f
            val maxY = PAGE_HEIGHT - MARGIN

            while (rowIndex < sheet.rows) {
                val rowHeight = computeRowHeight(sheet, rowIndex, colWidths)
                if (curY + rowHeight > maxY && curY > MARGIN + 50f) {
                    break
                }

                var curX = MARGIN
                for (c in 0 until sheet.cols) {
                    val w = colWidths[c]
                    val merge = sheet.findMergedRange(rowIndex, c)
                    if (merge != null && !merge.isOrigin(rowIndex, c)) {
                        curX += w
                        continue
                    }

                    val cellWidth = if (merge != null) {
                        (merge.startCol..merge.endCol).sumOf { colWidths[it].toDouble() }.toFloat()
                    } else w

                    val cellHeight = if (merge != null) {
                        (merge.startRow..merge.endRow).sumOf { r ->
                            computeRowHeight(sheet, r, colWidths).toDouble()
                        }.toFloat().coerceAtMost(maxY - curY)
                    } else rowHeight

                    val cellData = sheet.cellAt(rowIndex, c)
                    val rect = RectF(curX, curY, curX + cellWidth, curY + cellHeight)

                    if (includeFormatting && cellData.isHeader) {
                        canvas.drawRect(rect, headerFillPaint)
                    }
                    canvas.drawRect(rect, borderPaint)
                    drawCellText(canvas, cellData.rawText, rect, cellData.style.bold || cellData.isHeader, cellData.style.italic, cellData.style.underline, cellData.style.alignment)

                    curX += w
                }
                curY += rowHeight
                rowIndex++
            }

            pdf.finishPage(page)
            pageNum++
            if (sheet.rows == 0) break
        }
        return pageNum
    }

    private fun computeRowHeight(sheet: SheetData, row: Int, colWidths: List<Float>): Float {
        var maxH = 22f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f }
        for (c in 0 until sheet.cols) {
            val merge = sheet.findMergedRange(row, c)
            if (merge != null && !merge.isOrigin(row, c)) continue
            val text = sheet.cellAt(row, c).rawText
            if (text.isBlank()) continue
            val availW = (colWidths[c] - 8f).toInt().coerceAtLeast(24)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, availW).build()
            maxH = max(maxH, layout.height + 10f)
        }
        return maxH.coerceAtMost(140f)
    }

    private fun drawCellText(
        canvas: Canvas,
        text: String,
        rect: RectF,
        bold: Boolean,
        italic: Boolean,
        underline: Boolean,
        alignment: CellAlignment
    ) {
        if (text.isBlank()) return
        val styleBits = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1B1F")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, styleBits)
            isUnderlineText = underline
        }
        val availW = (rect.width() - 8f).toInt().coerceAtLeast(16)
        val layoutAlign = when (alignment) {
            CellAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
            CellAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            CellAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, availW)
            .setAlignment(layoutAlign)
            .build()

        canvas.save()
        canvas.clipRect(rect)
        canvas.translate(rect.left + 4f, rect.top + 4f)
        layout.draw(canvas)
        canvas.restore()
    }
}

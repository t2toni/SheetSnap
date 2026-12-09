package com.sheetsnap.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sheetsnap.app.export.CsvExporter
import com.sheetsnap.app.export.PdfExporter
import com.sheetsnap.app.export.XlsxExporter
import com.sheetsnap.app.model.CellDataType
import com.sheetsnap.app.model.EnhancementMode
import com.sheetsnap.app.model.ScanLanguage
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ocr.OcrEngine
import com.sheetsnap.app.ocr.TableBuilder
import com.sheetsnap.app.vision.ImagePreprocessor
import com.sheetsnap.app.vision.TableStructureDetector
import kotlinx.coroutines.runBlocking
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class SheetSnapInstrumentedTest {

    private val context by lazy { InstrumentationRegistry.getInstrumentation().targetContext }

    @Before
    fun initOpenCv() {
        assertTrue("OpenCV failed to load", OpenCVLoader.initLocal())
    }

    @Test
    fun endToEnd_clearPrintedTable_toRealXlsxPdfCsv() = runBlocking {
        val rows = listOf(
            listOf("Item", "Date", "Qty", "Amount"),
            listOf("Laptop", "12/01/2026", "2", "$1500.00"),
            listOf("Monitor", "14/01/2026", "4", "$800.00"),
            listOf("Keyboard", "15/01/2026", "10", "$250.00")
        )
        val bitmap = renderTableBitmap(rows, drawBorders = true, width = 1100, height = 520)

        val regions = TableStructureDetector.detectTableRegions(bitmap)
        assertTrue("Expected explicit bordered table", regions.isNotEmpty() && regions[0].hasExplicitBorders)

        val ocr = OcrEngine(context)
        val tokens = ocr.recognizeTokens(bitmap, ScanLanguage.ENGLISH)
        assertTrue("Expected OCR tokens > 5, got ${tokens.size}", tokens.size >= 6)

        val sheets = TableBuilder.buildSheets(
            regions = regions,
            tokens = tokens,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            confidenceThreshold = 0.75f,
            blurScore = 120f
        )
        assertTrue(sheets.isNotEmpty())
        val sheet = sheets[0]
        assertTrue("Expected >= 4 rows, got ${sheet.rows}", sheet.rows >= 4)
        assertTrue("Expected >= 4 cols, got ${sheet.cols}", sheet.cols >= 4)

        val wb = WorkbookData(
            id = "inst-1",
            title = "Device Test Sheet",
            sheets = sheets,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        // Verify genuine Apache POI XLSX works on Android ART runtime
        val xlsxOut = ByteArrayOutputStream()
        XlsxExporter.export(wb, xlsxOut, includeFormatting = true, highlightUncertain = true)
        val xlsxBytes = xlsxOut.toByteArray()
        assertTrue("XLSX output empty", xlsxBytes.size > 1000)

        val readBack = XSSFWorkbook(ByteArrayInputStream(xlsxBytes))
        assertEquals(sheets.size, readBack.numberOfSheets)
        readBack.close()

        // Verify PDF & CSV
        val pdfOut = ByteArrayOutputStream()
        PdfExporter.export(wb, pdfOut)
        assertTrue(pdfOut.size() > 500)

        val csvOut = ByteArrayOutputStream()
        CsvExporter.export(wb, csvOut)
        assertTrue(csvOut.toString("UTF-8").contains("Laptop"))
    }

    @Test
    fun endToEnd_borderlessAndMultiTableAndTilted_pipelineRunsCleanly() = runBlocking {
        // 1. Borderless table
        val borderlessRows = listOf(
            listOf("Product", "Price"),
            listOf("Apples", "120"),
            listOf("Oranges", "95")
        )
        val borderlessBmp = renderTableBitmap(borderlessRows, drawBorders = false, width = 800, height = 400)
        val bRegions = TableStructureDetector.detectTableRegions(borderlessBmp)
        val ocr = OcrEngine(context)
        val bTokens = ocr.recognizeTokens(borderlessBmp, ScanLanguage.ENGLISH)
        val bSheets = TableBuilder.buildSheets(bRegions, bTokens, borderlessBmp.width, borderlessBmp.height, 0.75f, 100f)
        assertTrue("Borderless table should produce >= 2 cols", bSheets[0].cols >= 2)

        // 2. Tilted photo -> detect & warp & enhance
        val tilted = rotateBitmap(
            renderTableBitmap(borderlessRows, drawBorders = true, width = 900, height = 450),
            angle = 7f
        )
        val det = ImagePreprocessor.detectDocumentAndTables(tilted)
        val warped = ImagePreprocessor.applyPerspectiveWarp(tilted, det.corners)
        val enhanced = ImagePreprocessor.enhanceForOcr(warped, EnhancementMode.CRISP_DOCUMENT, det.estimatedBlurScore)
        assertTrue(enhanced.width > 100 && enhanced.height > 100)

        // 3. Multiple tables in one bitmap
        val multiBmp = Bitmap.createBitmap(1000, 900, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val canvas = Canvas(multiBmp)
        val topTbl = renderTableBitmap(
            listOf(listOf("Region", "Total"), listOf("North", "400"), listOf("South", "350")),
            drawBorders = true,
            width = 900,
            height = 300
        )
        val botTbl = renderTableBitmap(
            listOf(listOf("Code", "Status"), listOf("A1", "OK"), listOf("B2", "HOLD")),
            drawBorders = true,
            width = 900,
            height = 300
        )
        canvas.drawBitmap(topTbl, 50f, 40f, null)
        canvas.drawBitmap(botTbl, 50f, 480f, null)

        val multiRegions = TableStructureDetector.detectTableRegions(multiBmp)
        assertTrue("Expected >= 2 detected tables, got ${multiRegions.size}", multiRegions.size >= 2)
    }

    @Test
    fun endToEnd_largeTable_andTamilTesseractOffline() = runBlocking {
        // Large 14-row table
        val largeRows = mutableListOf(listOf("ID", "Name", "Score", "Amount"))
        for (i in 1..13) {
            largeRows.add(listOf("$i", "Row$i", "${70 + i}", "$${100 + i * 5}"))
        }
        val largeBmp = renderTableBitmap(largeRows, drawBorders = true, width = 1000, height = 1100)
        val regions = TableStructureDetector.detectTableRegions(largeBmp)
        val ocr = OcrEngine(context)
        val tokens = ocr.recognizeTokens(largeBmp, ScanLanguage.ENGLISH)
        val sheets = TableBuilder.buildSheets(regions, tokens, largeBmp.width, largeBmp.height, 0.75f, 110f)
        assertTrue("Expected large table >= 10 rows, got ${sheets[0].rows}", sheets[0].rows >= 10)

        // Verify Tamil+English Tesseract engine initializes and runs offline cleanly
        val tamBmp = renderTableBitmap(
            listOf(
                listOf("பொருள்", "Qty", "Price"),
                listOf("அரிசி", "5", "450"),
                listOf("Sugar", "2", "120")
            ),
            drawBorders = false,
            width = 800,
            height = 380
        )
        val tamTokens = ocr.recognizeTokens(tamBmp, ScanLanguage.TAMIL_ENGLISH)
        assertTrue("Tesseract Tamil+English should extract tokens, got ${tamTokens.size}", tamTokens.isNotEmpty())
    }

    @Test
    fun endToEnd_slantedFaintGrayExcelSheet_extractsMultipleColumns() = runBlocking {
        // Reproduce faint-gray Excel gridlines + dark blue header + keystone perspective slant
        val rows = listOf(
            listOf("S.No.", "Name", "Ticket Number"),
            listOf("1", "ANGAPPAN A", "ZYP00002"),
            listOf("2", "BALAMURUGAN R", "SPD00043"),
            listOf("3", "LANSON SHANMUGASUNDHARAM", "DPD00147"),
            listOf("4", "POONKODI D", "ZCM00136"),
            listOf("5", "RAJAN KUMARAN", "ZCM00134"),
            listOf("6", "THANGAVEL S", "DMS00055"),
            listOf("Total", "6 people", "6 tickets")
        )
        val rawBmp = renderSlantedFaintExcelBitmap(rows, width = 1200, height = 900)
        val det = ImagePreprocessor.detectDocumentAndTables(rawBmp)
        val warped = ImagePreprocessor.applyPerspectiveWarp(rawBmp, det.corners)
        val enhanced = ImagePreprocessor.enhanceForOcr(warped, EnhancementMode.AUTO, det.estimatedBlurScore)

        val regions = TableStructureDetector.detectTableRegions(enhanced)
        val ocr = OcrEngine(context)
        val tokens = ocr.recognizeTokens(enhanced, ScanLanguage.ENGLISH)
        val sheets = TableBuilder.buildSheets(
            regions = regions,
            tokens = tokens,
            imageWidth = enhanced.width,
            imageHeight = enhanced.height,
            confidenceThreshold = 0.78f,
            blurScore = det.estimatedBlurScore
        )
        assertTrue(sheets.isNotEmpty())
        val sheet = sheets[0]
        assertTrue("Expected >= 3 columns, got ${sheet.cols}", sheet.cols >= 3)
        assertTrue("Expected >= 7 rows, got ${sheet.rows}", sheet.rows >= 7)
    }

    private fun renderSlantedFaintExcelBitmap(
        rows: List<List<String>>,
        width: Int,
        height: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val numRows = rows.size
        val rowH = (height - 80f) / numRows
        val colOffsets = floatArrayOf(40f, 170f, 820f)

        val headerBg = Paint().apply { color = Color.rgb(31, 78, 120) }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(208, 208, 208)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 32f
        }

        // Draw slanted table rows simulating perspective tilt (~7 deg left-edge drift)
        for (r in 0 until numRows) {
            val yTop = 40f + r * rowH
            val slantShift = r * 14f
            if (r == 0) {
                canvas.drawRect(40f + slantShift, yTop, width - 40f, yTop + rowH, headerBg)
            }
            canvas.drawLine(40f + slantShift, yTop + rowH, width - 40f, yTop + rowH, gridPaint)

            textPaint.color = if (r == 0) Color.WHITE else Color.BLACK
            textPaint.typeface = Typeface.create(
                Typeface.SANS_SERIF,
                if (r == 0 || r == numRows - 1) Typeface.BOLD else Typeface.NORMAL
            )
            for (c in rows[r].indices) {
                val x = colOffsets[c] + slantShift * (1f - c * 0.35f) + 12f
                val y = yTop + rowH * 0.68f
                canvas.drawText(rows[r][c], x, y, textPaint)
                if (c > 0) {
                    val lineX = colOffsets[c] + slantShift * (1f - c * 0.35f)
                    canvas.drawLine(lineX, yTop, lineX, yTop + rowH, gridPaint)
                }
            }
        }
        return bmp
    }

    private fun renderTableBitmap(
        rows: List<List<String>>,
        drawBorders: Boolean,
        width: Int,
        height: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val pad = 32f
        val tableW = width - pad * 2f
        val tableH = height - pad * 2f
        val numRows = rows.size
        val numCols = rows.maxOf { it.size }
        val rowH = tableH / numRows
        val colW = tableW / numCols

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = (rowH * 0.42f).coerceIn(24f, 44f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        if (drawBorders) {
            for (r in 0..numRows) {
                val y = pad + r * rowH
                canvas.drawLine(pad, y, pad + tableW, y, linePaint)
            }
            for (c in 0..numCols) {
                val x = pad + c * colW
                canvas.drawLine(x, pad, x, pad + tableH, linePaint)
            }
        }

        for (r in 0 until numRows) {
            textPaint.typeface = Typeface.create(
                Typeface.SANS_SERIF,
                if (r == 0) Typeface.BOLD else Typeface.NORMAL
            )
            for (c in 0 until rows[r].size) {
                val x = pad + c * colW + 14f
                val y = pad + r * rowH + rowH * 0.65f
                canvas.drawText(rows[r][c], x, y, textPaint)
            }
        }
        return bmp
    }

    private fun rotateBitmap(src: Bitmap, angle: Float): Bitmap {
        val out = Bitmap.createBitmap(src.width + 120, src.height + 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.DKGRAY)
        val m = Matrix().apply {
            postTranslate(60f, 60f)
            postRotate(angle, out.width / 2f, out.height / 2f)
        }
        canvas.drawBitmap(src, m, null)
        return out
    }
}

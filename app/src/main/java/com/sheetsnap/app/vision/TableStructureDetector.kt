package com.sheetsnap.app.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.sheetsnap.app.model.DetectedTableRegion
import com.sheetsnap.app.model.MergedRange
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Detects single or multiple table regions from a cropped/rectified document image using OpenCV
 * morphological line extraction, extracts grid coordinates (row Ys and col Xs), and infers
 * merged cells conservatively where internal horizontal or vertical dividing lines are absent.
 */
object TableStructureDetector {

    fun detectTableRegions(bitmap: Bitmap): List<DetectedTableRegion> {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)

        val binary = Mat()
        Imgproc.adaptiveThreshold(
            gray,
            binary,
            255.0,
            Imgproc.ADAPTIVE_THRESH_MEAN_C,
            Imgproc.THRESH_BINARY_INV,
            15,
            5.0
        )

        val hKernelLen = max(24, bitmap.width / 20)
        val vKernelLen = max(24, bitmap.height / 18)

        // Slight orthogonal pre-dilation lets 1px slightly-tilted gridlines survive MORPH_OPEN
        val binaryForH = Mat()
        val binaryForV = Mat()
        val hPreKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, 2.0))
        val vPreKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 1.0))
        Imgproc.dilate(binary, binaryForH, hPreKernel)
        Imgproc.dilate(binary, binaryForV, vPreKernel)

        val hKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(hKernelLen.toDouble(), 1.0))
        val vKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, vKernelLen.toDouble()))

        val hLines = Mat()
        val vLines = Mat()
        Imgproc.morphologyEx(binaryForH, hLines, Imgproc.MORPH_OPEN, hKernel)
        Imgproc.morphologyEx(binaryForV, vLines, Imgproc.MORPH_OPEN, vKernel)

        binaryForH.release()
        binaryForV.release()
        hPreKernel.release()
        vPreKernel.release()

        val hCloseKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(11.0, 1.0))
        val vCloseKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(1.0, 11.0))
        Imgproc.morphologyEx(hLines, hLines, Imgproc.MORPH_CLOSE, hCloseKernel)
        Imgproc.morphologyEx(vLines, vLines, Imgproc.MORPH_CLOSE, vCloseKernel)

        val dilateKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 2.0))
        Imgproc.dilate(hLines, hLines, dilateKernel)
        Imgproc.dilate(vLines, vLines, dilateKernel)

        val gridMask = Mat()
        Core.add(hLines, vLines, gridMask)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(
            gridMask.clone(),
            contours,
            hierarchy,
            Imgproc.RETR_EXTERNAL,
            Imgproc.CHAIN_APPROX_SIMPLE
        )

        val minTableW = bitmap.width * 0.22f
        val minTableH = bitmap.height * 0.10f

        val candidateBoxes = contours
            .map { Imgproc.boundingRect(it) }
            .filter { it.width >= minTableW && it.height >= minTableH }
            .map { Rect(it.x, it.y, it.x + it.width, it.y + it.height) }
            .sortedWith(compareBy({ it.top }, { it.left }))

        val mergedBoxes = mergeOverlappingRects(candidateBoxes)

        val regions = mutableListOf<DetectedTableRegion>()
        mergedBoxes.forEachIndexed { idx, box ->
            val roiH = hLines.submat(box.top, box.bottom, box.left, box.right)
            val roiV = vLines.submat(box.top, box.bottom, box.left, box.right)

            val rawRowYs = extractLinePositions(roiH, horizontal = true, ratioThreshold = 0.28f)
                .map { it + box.top }
            val rawColXs = extractLinePositions(roiV, horizontal = false, ratioThreshold = 0.32f)
                .map { it + box.left }

            val localRowYs = completeOuterBoundaries(
                rawRowYs,
                box.top.toFloat(),
                box.bottom.toFloat(),
                minPad = max(18f, box.height() * 0.035f)
            )
            val localColXs = completeOuterBoundaries(
                rawColXs,
                box.left.toFloat(),
                box.right.toFloat(),
                minPad = max(24f, box.width() * 0.04f)
            )

            if (localRowYs.size >= 2 && localColXs.size >= 2) {
                val merges = detectMergedCellsFromGrid(
                    hLines = hLines,
                    vLines = vLines,
                    rowYs = localRowYs,
                    colXs = localColXs
                )
                regions.add(
                    DetectedTableRegion(
                        tableIndex = idx,
                        boundingBox = box,
                        gridRowYs = localRowYs,
                        gridColXs = localColXs,
                        hasExplicitBorders = true,
                        mergedRanges = merges
                    )
                )
            }

            roiH.release()
            roiV.release()
        }

        rgba.release()
        gray.release()
        binary.release()
        hKernel.release()
        vKernel.release()
        hCloseKernel.release()
        vCloseKernel.release()
        hLines.release()
        vLines.release()
        dilateKernel.release()
        gridMask.release()
        hierarchy.release()
        contours.forEach { it.release() }

        if (regions.isEmpty()) {
            return listOf(
                DetectedTableRegion(
                    tableIndex = 0,
                    boundingBox = Rect(0, 0, bitmap.width, bitmap.height),
                    gridRowYs = emptyList(),
                    gridColXs = emptyList(),
                    hasExplicitBorders = false,
                    mergedRanges = emptyList()
                )
            )
        }
        return regions
    }

    private fun extractLinePositions(
        lineMask: Mat,
        horizontal: Boolean,
        ratioThreshold: Float
    ): List<Float> {
        val count = if (horizontal) lineMask.rows() else lineMask.cols()
        val span = if (horizontal) lineMask.cols() else lineMask.rows()
        if (count == 0 || span == 0) return emptyList()

        val reduced = Mat()
        Core.reduce(
            lineMask,
            reduced,
            if (horizontal) 1 else 0,
            Core.REDUCE_SUM,
            CvType.CV_32F
        )

        val threshold = span * 255f * ratioThreshold
        val activeIndices = mutableListOf<Int>()
        for (i in 0 until count) {
            val value = if (horizontal) reduced.get(i, 0)[0] else reduced.get(0, i)[0]
            if (value >= threshold) {
                activeIndices.add(i)
            }
        }
        reduced.release()

        if (activeIndices.isEmpty()) return emptyList()

        // Keep clustering gap small so tightly-spaced spreadsheet rows don't fuse together
        val clustered = mutableListOf<Float>()
        var clusterStart = activeIndices[0]
        var prev = activeIndices[0]
        val maxGap = max(3, count / 400)

        for (i in 1 until activeIndices.size) {
            val cur = activeIndices[i]
            if (cur - prev <= maxGap) {
                prev = cur
            } else {
                clustered.add((clusterStart + prev) / 2f)
                clusterStart = cur
                prev = cur
            }
        }
        clustered.add((clusterStart + prev) / 2f)
        return clustered
    }

    private fun detectMergedCellsFromGrid(
        hLines: Mat,
        vLines: Mat,
        rowYs: List<Float>,
        colXs: List<Float>
    ): List<MergedRange> {
        val numRows = rowYs.size - 1
        val numCols = colXs.size - 1
        if (numRows <= 0 || numCols <= 0) return emptyList()

        val visited = Array(numRows) { BooleanArray(numCols) }
        val merges = mutableListOf<MergedRange>()

        for (r in 0 until numRows) {
            for (c in 0 until numCols) {
                if (visited[r][c]) continue

                var endCol = c
                while (endCol + 1 < numCols && isDefinitelyMissingVerticalSeparator(vLines, rowYs[r], rowYs[r + 1], colXs[endCol + 1])) {
                    endCol++
                }

                var endRow = r
                while (endRow + 1 < numRows) {
                    var allDefinitelyMissingH = true
                    for (cc in c..endCol) {
                        if (!isDefinitelyMissingHorizontalSeparator(hLines, colXs[cc], colXs[cc + 1], rowYs[endRow + 1])) {
                            allDefinitelyMissingH = false
                            break
                        }
                    }
                    if (!allDefinitelyMissingH) break
                    endRow++
                }

                for (rr in r..endRow) {
                    for (cc in c..endCol) {
                        visited[rr][cc] = true
                    }
                }

                if (endRow > r || endCol > c) {
                    if (!(r == 0 && c == 0 && endRow == numRows - 1 && endCol == numCols - 1)) {
                        merges.add(MergedRange(r, c, endRow, endCol))
                    }
                }
            }
        }
        return merges
    }

    private fun isDefinitelyMissingVerticalSeparator(vLines: Mat, yTop: Float, yBottom: Float, xLine: Float): Boolean {
        val y0 = yTop.toInt().coerceIn(0, vLines.rows() - 1)
        val y1 = yBottom.toInt().coerceIn(y0 + 1, vLines.rows())
        val x0 = (xLine.toInt() - 5).coerceIn(0, vLines.cols() - 1)
        val x1 = (xLine.toInt() + 6).coerceIn(x0 + 1, vLines.cols())
        val roi = vLines.submat(y0, y1, x0, x1)
        val nonZero = Core.countNonZero(roi)
        roi.release()
        val expectedHeight = (y1 - y0).coerceAtLeast(1)
        // Only treat as merged when the divider is truly absent (< 10% pixels), not merely faint
        return nonZero < expectedHeight * 0.10f
    }

    private fun isDefinitelyMissingHorizontalSeparator(hLines: Mat, xLeft: Float, xRight: Float, yLine: Float): Boolean {
        val x0 = xLeft.toInt().coerceIn(0, hLines.cols() - 1)
        val x1 = xRight.toInt().coerceIn(x0 + 1, hLines.cols())
        val y0 = (yLine.toInt() - 5).coerceIn(0, hLines.rows() - 1)
        val y1 = (yLine.toInt() + 6).coerceIn(y0 + 1, hLines.rows())
        val roi = hLines.submat(y0, y1, x0, x1)
        val nonZero = Core.countNonZero(roi)
        roi.release()
        val expectedWidth = (x1 - x0).coerceAtLeast(1)
        return nonZero < expectedWidth * 0.10f
    }

    private fun mergeOverlappingRects(rects: List<Rect>): List<Rect> {
        if (rects.size <= 1) return rects
        val result = mutableListOf<Rect>()
        for (rect in rects) {
            val existingIdx = result.indexOfFirst { existing ->
                val inter = Rect()
                inter.setIntersect(existing, rect) &&
                    abs(inter.width() * inter.height()) > min(
                        existing.width() * existing.height(),
                        rect.width() * rect.height()
                    ) * 0.25f
            }
            if (existingIdx >= 0) {
                val e = result[existingIdx]
                result[existingIdx] = Rect(
                    min(e.left, rect.left),
                    min(e.top, rect.top),
                    max(e.right, rect.right),
                    max(e.bottom, rect.bottom)
                )
            } else {
                result.add(rect)
            }
        }
        return result
    }

    private fun completeOuterBoundaries(
        detected: List<Float>,
        boxStart: Float,
        boxEnd: Float,
        minPad: Float
    ): List<Float> {
        if (detected.isEmpty()) return emptyList()
        val out = detected.toMutableList()
        if (out.first() - boxStart > minPad) {
            out.add(0, boxStart)
        }
        if (boxEnd - out.last() > minPad) {
            out.add(boxEnd)
        }
        return out
    }
}

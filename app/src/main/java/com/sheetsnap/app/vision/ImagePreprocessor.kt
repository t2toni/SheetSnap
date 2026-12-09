package com.sheetsnap.app.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.sheetsnap.app.model.DocumentDetectionResult
import com.sheetsnap.app.model.EnhancementMode
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImagePreprocessor {

    fun loadBitmapWithExif(context: Context, uri: Uri, maxDimension: Int = 2400): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        return applyExifOrientation(decoded, orientation)
    }

    fun saveBitmap(bitmap: Bitmap, destFile: File, quality: Int = 92): File {
        destFile.parentFile?.mkdirs()
        FileOutputStream(destFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        return destFile
    }

    fun rotateBitmap90(bitmap: Bitmap, clockwise: Boolean): Bitmap {
        val matrix = Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun detectDocumentAndTables(bitmap: Bitmap): DocumentDetectionResult {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)

        val blurScore = computeBlurScore(gray)
        val skew = estimateSkewAngle(gray)
        val corners = detectQuadCorners(gray)
        val tables = TableStructureDetector.detectTableRegions(bitmap)

        rgba.release()
        gray.release()

        return DocumentDetectionResult(
            corners = corners,
            detectedTableCount = tables.size.coerceAtLeast(1),
            estimatedBlurScore = blurScore,
            skewAngleDegrees = skew
        )
    }

    fun applyPerspectiveWarp(bitmap: Bitmap, normalizedCorners: List<PointF>): Bitmap {
        if (normalizedCorners.size != 4) return bitmap
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val ordered = orderCorners(
            normalizedCorners.map {
                PointF(
                    (it.x.coerceIn(0f, 1f)) * w,
                    (it.y.coerceIn(0f, 1f)) * h
                )
            }
        )

        val tl = ordered[0]
        val tr = ordered[1]
        val br = ordered[2]
        val bl = ordered[3]

        val widthTop = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble())
        val widthBottom = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble())
        val targetWidth = max(widthTop, widthBottom).roundToInt().coerceIn(320, 3200)

        val heightLeft = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble())
        val heightRight = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble())
        val targetHeight = max(heightLeft, heightRight).roundToInt().coerceIn(320, 3600)

        val srcMat = MatOfPoint2f(
            Point(tl.x.toDouble(), tl.y.toDouble()),
            Point(tr.x.toDouble(), tr.y.toDouble()),
            Point(br.x.toDouble(), br.y.toDouble()),
            Point(bl.x.toDouble(), bl.y.toDouble())
        )
        val dstMat = MatOfPoint2f(
            Point(0.0, 0.0),
            Point((targetWidth - 1).toDouble(), 0.0),
            Point((targetWidth - 1).toDouble(), (targetHeight - 1).toDouble()),
            Point(0.0, (targetHeight - 1).toDouble())
        )

        val srcImg = Mat()
        Utils.bitmapToMat(bitmap, srcImg)
        val transform = Imgproc.getPerspectiveTransform(srcMat, dstMat)
        val warped = Mat()
        Imgproc.warpPerspective(
            srcImg,
            warped,
            transform,
            Size(targetWidth.toDouble(), targetHeight.toDouble()),
            Imgproc.INTER_CUBIC,
            Core.BORDER_REPLICATE,
            Scalar(255.0, 255.0, 255.0, 255.0)
        )

        val outBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(warped, outBitmap)

        srcMat.release()
        dstMat.release()
        srcImg.release()
        transform.release()
        warped.release()

        return deskewBitmap(outBitmap)
    }

    fun deskewBitmap(bitmap: Bitmap): Bitmap {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)

        val angle = estimateSkewAngle(gray)
        if (abs(angle) < 0.35f || abs(angle) > 18f) {
            rgba.release()
            gray.release()
            return bitmap
        }

        val center = Point(rgba.cols() / 2.0, rgba.rows() / 2.0)
        val rotMatrix = Imgproc.getRotationMatrix2D(center, angle.toDouble(), 1.0)
        val rotated = Mat()
        Imgproc.warpAffine(
            rgba,
            rotated,
            rotMatrix,
            rgba.size(),
            Imgproc.INTER_CUBIC,
            Core.BORDER_REPLICATE,
            Scalar(255.0, 255.0, 255.0, 255.0)
        )
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rotated, out)

        rgba.release()
        gray.release()
        rotMatrix.release()
        rotated.release()
        return out
    }

    fun enhanceForOcr(
        bitmap: Bitmap,
        mode: EnhancementMode,
        blurScore: Float = 100f
    ): Bitmap {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap, rgba)
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)

        val processedBgr = when (mode) {
            EnhancementMode.BALANCED -> enhanceBalanced(bgr, sharpen = blurScore < 75f)
            EnhancementMode.CRISP_DOCUMENT -> enhanceCrispDocument(bgr)
            EnhancementMode.AUTO -> {
                if (blurScore < 60f) {
                    enhanceCrispDocument(bgr)
                } else {
                    enhanceBalanced(bgr, sharpen = blurScore < 110f)
                }
            }
        }

        val outRgba = Mat()
        Imgproc.cvtColor(processedBgr, outRgba, Imgproc.COLOR_BGR2RGBA)
        val outBitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, outBitmap)

        rgba.release()
        bgr.release()
        processedBgr.release()
        outRgba.release()
        return outBitmap
    }

    private fun enhanceBalanced(bgr: Mat, sharpen: Boolean): Mat {
        val lab = Mat()
        Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab)
        val channels = ArrayList<Mat>(3)
        Core.split(lab, channels)

        val clahe = Imgproc.createCLAHE(1.4, Size(8.0, 8.0))
        val enhancedL = Mat()
        clahe.apply(channels[0], enhancedL)
        channels[0].release()
        channels[0] = enhancedL

        val mergedLab = Mat()
        Core.merge(channels, mergedLab)
        channels.forEach { it.release() }

        val result = Mat()
        Imgproc.cvtColor(mergedLab, result, Imgproc.COLOR_Lab2BGR)
        lab.release()
        mergedLab.release()

        if (!sharpen) return result

        val blurred = Mat()
        Imgproc.GaussianBlur(result, blurred, Size(0.0, 0.0), 1.0)
        val sharpened = Mat()
        Core.addWeighted(result, 1.18, blurred, -0.18, 0.0, sharpened)
        result.release()
        blurred.release()
        return sharpened
    }

    private fun enhanceCrispDocument(bgr: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)

        // Illumination normalization removes shadows from angled smartphone shots
        val kernelSize = max(15, (min(gray.cols(), gray.rows()) / 28) or 1)
        val bgKernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(kernelSize.toDouble(), kernelSize.toDouble())
        )
        val background = Mat()
        Imgproc.morphologyEx(gray, background, Imgproc.MORPH_CLOSE, bgKernel)

        val grayFloat = Mat()
        val bgFloat = Mat()
        gray.convertTo(grayFloat, CvType.CV_32F)
        background.convertTo(bgFloat, CvType.CV_32F)
        Core.max(bgFloat, Scalar(1.0), bgFloat)

        val normalized = Mat()
        Core.divide(grayFloat, bgFloat, normalized, 255.0)
        val norm8u = Mat()
        normalized.convertTo(norm8u, CvType.CV_8U)

        val clahe = Imgproc.createCLAHE(2.4, Size(8.0, 8.0))
        val contrasted = Mat()
        clahe.apply(norm8u, contrasted)

        val blurred = Mat()
        Imgproc.GaussianBlur(contrasted, blurred, Size(0.0, 0.0), 1.2)
        val crisp = Mat()
        Core.addWeighted(contrasted, 1.5, blurred, -0.5, 0.0, crisp)

        val resultBgr = Mat()
        Imgproc.cvtColor(crisp, resultBgr, Imgproc.COLOR_GRAY2BGR)

        gray.release()
        bgKernel.release()
        background.release()
        grayFloat.release()
        bgFloat.release()
        normalized.release()
        norm8u.release()
        contrasted.release()
        blurred.release()
        crisp.release()
        return resultBgr
    }

    private fun detectQuadCorners(gray: Mat): List<PointF> {
        val targetWidth = 640.0
        val scale = targetWidth / max(1, gray.cols()).toDouble()
        val smallHeight = max(1, (gray.rows() * scale).roundToInt())
        val small = Mat()
        Imgproc.resize(gray, small, Size(targetWidth, smallHeight.toDouble()))

        val blurred = Mat()
        Imgproc.GaussianBlur(small, blurred, Size(5.0, 5.0), 0.0)
        val edges = Mat()
        Imgproc.Canny(blurred, edges, 50.0, 150.0)

        val morphKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val closed = Mat()
        Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, morphKernel)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(closed, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        val minArea = small.cols() * small.rows() * 0.45
        var bestQuad: List<PointF>? = null
        var bestArea = 0.0

        for (contour in contours.sortedByDescending { Imgproc.contourArea(it) }.take(8)) {
            val area = Imgproc.contourArea(contour)
            if (area < minArea) break
            val pts2f = MatOfPoint2f(*contour.toArray())
            val peri = Imgproc.arcLength(pts2f, true)
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(pts2f, approx, 0.025 * peri, true)
            if (approx.total() == 4L && area > bestArea) {
                val arr = approx.toArray()
                val ordered = orderCorners(
                    arr.map {
                        PointF(
                            (it.x / small.cols()).toFloat().coerceIn(0f, 1f),
                            (it.y / small.rows()).toFloat().coerceIn(0f, 1f)
                        )
                    }
                )
                // Only snap to quad if it doesn't slice through edge content near top/bottom/sides
                val minX = ordered.minOf { it.x }
                val maxX = ordered.maxOf { it.x }
                val minY = ordered.minOf { it.y }
                val maxY = ordered.maxOf { it.y }
                val clipsTopOrSides = hasDenseEdgesOutsideRect(edges, minX, minY, maxX, maxY)
                if (!clipsTopOrSides) {
                    bestQuad = listOf(
                        PointF((ordered[0].x - 0.015f).coerceIn(0f, 1f), (ordered[0].y - 0.015f).coerceIn(0f, 1f)),
                        PointF((ordered[1].x + 0.015f).coerceIn(0f, 1f), (ordered[1].y - 0.015f).coerceIn(0f, 1f)),
                        PointF((ordered[2].x + 0.015f).coerceIn(0f, 1f), (ordered[2].y + 0.015f).coerceIn(0f, 1f)),
                        PointF((ordered[3].x - 0.015f).coerceIn(0f, 1f), (ordered[3].y + 0.015f).coerceIn(0f, 1f))
                    )
                    bestArea = area
                }
            }
            pts2f.release()
            approx.release()
        }

        small.release()
        blurred.release()
        edges.release()
        morphKernel.release()
        closed.release()
        hierarchy.release()
        contours.forEach { it.release() }

        return bestQuad ?: listOf(
            PointF(0.01f, 0.01f),
            PointF(0.99f, 0.01f),
            PointF(0.99f, 0.99f),
            PointF(0.01f, 0.99f)
        )
    }

    fun orderCorners(points: List<PointF>): List<PointF> {
        if (points.size != 4) return points
        val sortedBySum = points.sortedBy { it.x + it.y }
        val tl = sortedBySum.first()
        val br = sortedBySum.last()
        val remaining = points.filter { it !== tl && it !== br }
        val tr = remaining.maxByOrNull { it.x - it.y } ?: remaining.first()
        val bl = remaining.minByOrNull { it.x - it.y } ?: remaining.last()
        return listOf(tl, tr, br, bl)
    }

    private fun hasDenseEdgesOutsideRect(
        edges: Mat,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float
    ): Boolean {
        val w = edges.cols()
        val h = edges.rows()
        if (w <= 0 || h <= 0) return false
        val y0 = (minY * h).roundToInt().coerceIn(0, h)
        if (y0 > h * 0.06f) {
            val topStrip = edges.submat(0, y0, 0, w)
            val density = Core.countNonZero(topStrip).toFloat() / (y0 * w).coerceAtLeast(1)
            topStrip.release()
            if (density > 0.035f) return true
        }
        val x0 = (minX * w).roundToInt().coerceIn(0, w)
        if (x0 > w * 0.06f) {
            val leftStrip = edges.submat(0, h, 0, x0)
            val density = Core.countNonZero(leftStrip).toFloat() / (x0 * h).coerceAtLeast(1)
            leftStrip.release()
            if (density > 0.035f) return true
        }
        val x1 = (maxX * w).roundToInt().coerceIn(0, w)
        if (w - x1 > w * 0.06f) {
            val rightStrip = edges.submat(0, h, x1, w)
            val density = Core.countNonZero(rightStrip).toFloat() / ((w - x1) * h).coerceAtLeast(1)
            rightStrip.release()
            if (density > 0.035f) return true
        }
        val y1 = (maxY * h).roundToInt().coerceIn(0, h)
        if (h - y1 > h * 0.08f) {
            val bottomStrip = edges.submat(y1, h, 0, w)
            val density = Core.countNonZero(bottomStrip).toFloat() / ((h - y1) * w).coerceAtLeast(1)
            bottomStrip.release()
            if (density > 0.04f) return true
        }
        return false
    }

    private fun computeBlurScore(gray: Mat): Float {
        val laplacian = Mat()
        Imgproc.Laplacian(gray, laplacian, CvType.CV_64F)
        val mean = MatOfDouble()
        val stddev = MatOfDouble()
        Core.meanStdDev(laplacian, mean, stddev)
        val sigma = stddev.get(0, 0)?.firstOrNull() ?: 10.0
        laplacian.release()
        mean.release()
        stddev.release()
        return (sigma * sigma).toFloat()
    }

    private fun estimateSkewAngle(gray: Mat): Float {
        val smallW = 720.0
        val scale = smallW / max(1, gray.cols()).toDouble()
        val smallH = max(1, (gray.rows() * scale).roundToInt())
        val small = Mat()
        Imgproc.resize(gray, small, Size(smallW, smallH.toDouble()))

        val edges = Mat()
        Imgproc.Canny(small, edges, 25.0, 80.0)
        val lines = Mat()
        Imgproc.HoughLinesP(edges, lines, 1.0, Math.PI / 180.0, 65, smallW * 0.18, 18.0)

        val angles = mutableListOf<Float>()
        for (i in 0 until lines.rows()) {
            val l = lines.get(i, 0) ?: continue
            val dx = l[2] - l[0]
            val dy = l[3] - l[1]
            if (abs(dx) > abs(dy) * 2.5) {
                val deg = Math.toDegrees(atan2(dy, dx)).toFloat()
                if (abs(deg) <= 18f) angles.add(deg)
            }
        }

        small.release()
        edges.release()
        lines.release()

        if (angles.isEmpty()) return 0f
        angles.sort()
        return angles[angles.size / 2]
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}

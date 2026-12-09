package com.sheetsnap.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import com.sheetsnap.app.model.OcrToken
import com.sheetsnap.app.model.ScanLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Fully offline OCR engine supporting:
 * - Google ML Kit Latin Text Recognition (with element-level confidence & bounding boxes)
 * - Tesseract4Android for Tamil and Bilingual (Tamil + English) sheets using bundled tessdata
 */
class OcrEngine(private val context: Context) {

    suspend fun recognizeTokens(
        bitmap: Bitmap,
        language: ScanLanguage
    ): List<OcrToken> = withContext(Dispatchers.Default) {
        when (language) {
            ScanLanguage.ENGLISH -> recognizeWithMlKit(bitmap)
            ScanLanguage.TAMIL_ENGLISH -> recognizeWithTesseract(bitmap, "tam+eng")
            ScanLanguage.TAMIL -> recognizeWithTesseract(bitmap, "tam")
        }
    }

    private suspend fun recognizeWithMlKit(bitmap: Bitmap): List<OcrToken> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = recognizer.process(image).await()
            val tokens = mutableListOf<OcrToken>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    if (line.elements.isNotEmpty()) {
                        for (element in line.elements) {
                            val box = element.boundingBox ?: continue
                            val text = element.text.trim()
                            if (text.isEmpty()) continue
                            val conf = element.confidence
                                .takeIf { !it.isNaN() && it > 0f }
                                ?: line.confidence.takeIf { !it.isNaN() && it > 0f }
                                ?: 0.85f
                            tokens.add(OcrToken(text = text, boundingBox = box, confidence = conf))
                        }
                    } else {
                        val box = line.boundingBox ?: continue
                        val text = line.text.trim()
                        if (text.isEmpty()) continue
                        val conf = line.confidence.takeIf { !it.isNaN() && it > 0f } ?: 0.85f
                        tokens.add(OcrToken(text = text, boundingBox = box, confidence = conf))
                    }
                }
            }
            tokens
        } finally {
            recognizer.close()
        }
    }

    private fun recognizeWithTesseract(bitmap: Bitmap, tessLang: String): List<OcrToken> {
        ensureTessDataCopied()
        val dataPath = context.filesDir.absolutePath
        val api = TessBaseAPI()
        return try {
            val initialized = api.init(dataPath, tessLang)
            if (!initialized) {
                Log.e(TAG, "Tesseract failed to initialize for $tessLang")
                return emptyList()
            }
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            api.setImage(bitmap)
            // Trigger recognition before reading iterator
            val rawText = api.utF8Text
            Log.d(TAG, "Tesseract ($tessLang) extracted ${rawText?.length ?: 0} chars")

            var tokens = readTesseractTokens(api)
            if (tokens.isEmpty()) {
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                api.setImage(bitmap)
                api.utF8Text
                tokens = readTesseractTokens(api)
            }
            tokens
        } finally {
            api.recycle()
        }
    }

    private fun readTesseractTokens(api: TessBaseAPI): List<OcrToken> {
        val tokens = mutableListOf<OcrToken>()
        val iterator = api.resultIterator ?: return emptyList()
        try {
            iterator.begin()
            do {
                val word = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim()
                val box = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                val conf = (iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD) / 100f)
                    .coerceIn(0.05f, 1.0f)
                if (!word.isNullOrEmpty() && box != null && box.width() > 0 && box.height() > 0) {
                    tokens.add(OcrToken(text = word, boundingBox = box, confidence = conf))
                }
            } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally {
            iterator.delete()
        }
        return tokens
    }

    private fun ensureTessDataCopied() {
        val tessDir = File(context.filesDir, "tessdata")
        if (!tessDir.exists()) tessDir.mkdirs()

        val requiredFiles = listOf("eng.traineddata", "tam.traineddata")
        for (fileName in requiredFiles) {
            val outFile = File(tessDir, fileName)
            if (!outFile.exists() || outFile.length() == 0L) {
                context.assets.open("tessdata/$fileName").use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "OcrEngine"
    }
}

package com.sheetsnap.app.ocr

import com.sheetsnap.app.model.CellAlignment
import com.sheetsnap.app.model.CellDataType
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ValueClassifier {

    private val currencyRegex = Regex(
        """^\s*[-+]?\s*(?:[₹$€£¥]|Rs\.?|INR|USD|EUR)\s*[\d,]+(?:\.\d+)?\s*$|^\s*[-+]?\s*[\d,]+(?:\.\d+)?\s*(?:[₹$€£¥]|Rs\.?|INR|USD|EUR)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val numberRegex = Regex(
        """^\s*[-+]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?\s*%?\s*$"""
    )

    private val datePatterns = listOf(
        "dd/MM/yyyy",
        "MM/dd/yyyy",
        "yyyy-MM-dd",
        "dd-MM-yyyy",
        "dd-MMM-yyyy",
        "dd MMM yyyy",
        "MMM dd, yyyy",
        "dd/MM/yy",
        "MM/dd/yy",
        "yyyy/MM/dd"
    )

    fun classify(rawText: String): CellDataType {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return CellDataType.EMPTY
        if (currencyRegex.matches(trimmed)) return CellDataType.CURRENCY
        if (parseDate(trimmed) != null) return CellDataType.DATE
        if (numberRegex.matches(trimmed)) return CellDataType.NUMBER
        return CellDataType.TEXT
    }

    fun defaultAlignmentFor(type: CellDataType, isHeader: Boolean): CellAlignment {
        if (isHeader) return CellAlignment.CENTER
        return when (type) {
            CellDataType.NUMBER, CellDataType.CURRENCY -> CellAlignment.RIGHT
            CellDataType.DATE -> CellAlignment.CENTER
            CellDataType.TEXT, CellDataType.EMPTY -> CellAlignment.LEFT
        }
    }

    fun parseNumericValue(rawText: String): Double? {
        val cleaned = rawText
            .replace(Regex("""[₹$€£¥,\s]|Rs\.?|INR|USD|EUR""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.endsWith("%")) {
            val num = cleaned.dropLast(1).toDoubleOrNull() ?: return null
            return num / 100.0
        }
        return cleaned.toDoubleOrNull()
    }

    fun isPercentage(rawText: String): Boolean = rawText.trim().endsWith("%")

    fun detectCurrencySymbol(rawText: String): String {
        val t = rawText.trim()
        return when {
            t.contains("₹") || t.contains("INR", ignoreCase = true) || t.contains("Rs", ignoreCase = true) -> "₹"
            t.contains("€") || t.contains("EUR", ignoreCase = true) -> "€"
            t.contains("£") -> "£"
            t.contains("¥") -> "¥"
            else -> "$"
        }
    }

    fun parseDate(rawText: String): Date? {
        val trimmed = rawText.trim()
        if (trimmed.length < 6 || trimmed.length > 24) return null
        if (!trimmed.any { it.isDigit() }) return null
        if (!trimmed.contains('/') && !trimmed.contains('-') && !trimmed.contains(' ')) return null

        for (pattern in datePatterns) {
            val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                isLenient = false
            }
            try {
                val parsed = sdf.parse(trimmed)
                if (parsed != null) return parsed
            } catch (_: ParseException) {
                // try next pattern
            }
        }
        return null
    }
}

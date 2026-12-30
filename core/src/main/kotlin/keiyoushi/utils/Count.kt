package keiyoushi.utils

import kotlin.math.roundToLong

/**
 * Reads the first count in a text as sites show it, for `SManga.stats`: `"12,700,538"` and `"119.111"` (separators
 * are grouping), `"2.7K views"`, `"3,8k"`, `"1.7M"`, `"2B"` (before a suffix, `.` or `,` is the decimal mark).
 * Returns `null` for text without a number.
 */
fun String.parseCount(): Long? {
    val match = COUNT_REGEX.find(this) ?: return null
    val (number, suffix) = match.destructured
    val multiplier = when (suffix.uppercase()) {
        "K" -> 1_000.0
        "M" -> 1_000_000.0
        "B" -> 1_000_000_000.0
        else -> return number.filter(Char::isDigit).toLongOrNull()
    }
    return number.replace(',', '.').toDoubleOrNull()?.let { (it * multiplier).roundToLong() }
}

private val COUNT_REGEX = Regex("""(\d[\d.,]*)\s*(?:([KMB])\b)?""", RegexOption.IGNORE_CASE)

package com.hayderameen.accountant.ui

import com.hayderameen.accountant.domain.toLocalDate
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

fun formatMoney(cents: Long, currency: String): String {
    val format = NumberFormat.getCurrencyInstance(Locale.getDefault())
    runCatching { format.currency = Currency.getInstance(currency) }
    format.minimumFractionDigits = 2
    format.maximumFractionDigits = 2
    return format.format(cents / 100.0)
}

/** "12.5" → 1250 cents; null when not a positive amount. */
fun parseCents(text: String): Long? {
    val value = text.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
    val cents = value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
    return cents.takeIf { it > 0 }
}

fun centsToInput(cents: Long): String = "%.2f".format(Locale.US, cents / 100.0)

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
private val dayFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val shortDay = DateTimeFormatter.ofPattern("EEE")
private val timeFormat = DateTimeFormatter.ofPattern("h:mm a")

fun YearMonth.label(): String = format(monthFormat)
fun LocalDate.dayLabel(): String = format(dayFormat)
fun LocalDate.mediumLabel(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
fun Long.weekdayShort(): String = toLocalDate().format(shortDay).uppercase()
fun Long.timeLabel(): String =
    java.time.Instant.ofEpochMilli(this).atZone(com.hayderameen.accountant.domain.zone).format(timeFormat)

fun Long.agoLabel(now: Long = System.currentTimeMillis()): String {
    val seconds = (now - this) / 1000
    return when {
        seconds < 45 -> "just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86_400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86_400}d ago"
    }
}

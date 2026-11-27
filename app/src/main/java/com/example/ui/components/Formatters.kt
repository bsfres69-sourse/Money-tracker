package com.example.ui.components

import com.example.model.CurrencyOption
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val russianMonthsNominative = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
)

private val russianLocale: Locale = Locale.Builder().setLanguage("ru").setRegion("RU").build()

fun formatCurrency(amount: Double, currency: CurrencyOption, showDecimalsIfNonZero: Boolean = true): String {
    val symbols = DecimalFormatSymbols(russianLocale).apply {
        groupingSeparator = ' '
        decimalSeparator = ','
    }
    val isWhole = abs(amount - amount.roundToLong()) < 0.005
    val pattern = if (!showDecimalsIfNonZero || isWhole) "#,##0" else "#,##0.##"
    val formatted = DecimalFormat(pattern, symbols).format(amount)
    return "$formatted ${currency.symbol}"
}

fun formatMonthYearRu(year: Int, monthZeroBased: Int): String {
    val monthName = russianMonthsNominative.getOrElse(monthZeroBased) { "" }
    return "$monthName $year"
}

fun formatDayHeaderRu(epochMillis: Long): String {
    val target = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    return when {
        isSameDay(target, today) -> "Сегодня"
        isSameDay(target, yesterday) -> "Вчера"
        else -> SimpleDateFormat("d MMMM", russianLocale).format(Date(epochMillis))
    }
}

fun formatShortDateRu(epochMillis: Long): String {
    val target = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    return when {
        isSameDay(target, today) -> "Сегодня"
        isSameDay(target, yesterday) -> "Вчера"
        else -> SimpleDateFormat("d MMM", russianLocale).format(Date(epochMillis))
    }
}

fun dayBucketKey(epochMillis: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = epochMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

private fun isSameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

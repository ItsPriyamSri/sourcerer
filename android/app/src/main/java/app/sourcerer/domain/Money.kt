package app.sourcerer.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

// JS Math.round rounds ties toward positive infinity, unlike Kotlin's round.
internal fun jsRound(n: Double): Double = floor(n) + if (n - floor(n) >= 0.5) 1.0 else 0.0

fun round2(n: Double): Double = jsRound((n + 2.220446049250313e-16) * 100) / 100
fun clamp(n: Double, lo: Double, hi: Double): Double = minOf(hi, maxOf(lo, n))

fun formatMoney(n: Double, currency: String = "USD"): String {
    val showCents = abs(n - jsRound(n)) > 0.004 && abs(n) < 1000
    return NumberFormat.getCurrencyInstance(Locale.US).apply {
        this.currency = Currency.getInstance(currency)
        minimumFractionDigits = if (showCents) 2 else 0
        maximumFractionDigits = minimumFractionDigits
        roundingMode = RoundingMode.HALF_UP
    // Intl rounds the decimal representation; avoid DecimalFormat's binary-double ties.
    }.format(if (n.isFinite() && n != 0.0) BigDecimal.valueOf(n) else n)
}

internal fun numberText(n: Double): String =
    if (n.isFinite() && n == floor(n) && abs(n) < Long.MAX_VALUE.toDouble()) n.toLong().toString()
    else n.toString()

fun formatMultiple(n: Double): String = if (!n.isFinite()) "—"
else "${numberText(if (n >= 100) jsRound(n) else jsRound(n * 10) / 10)}×"

fun formatPercent(fraction: Double): String = "${numberText(jsRound(fraction * 100))}%"
fun formatRange(low: Double, high: Double, currency: String = "USD"): String =
    "${formatMoney(low, currency)} – ${formatMoney(high, currency)}"

package app.sourcerer.domain

import kotlin.math.ceil
import kotlin.math.floor

fun median(xs: List<Double>): Double {
    if (xs.isEmpty()) return Double.NaN
    val sorted = xs.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 != 0) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
}

fun quantile(xs: List<Double>, q: Double): Double {
    if (xs.isEmpty()) return Double.NaN
    val sorted = xs.sorted()
    val pos = (sorted.size - 1) * q
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return if (lo == hi) sorted[lo] else sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
}

fun trimmedMean(xs: List<Double>, trim: Double = 0.1): Double {
    if (xs.isEmpty()) return Double.NaN
    val sorted = xs.sorted()
    val cut = floor(sorted.size * trim).toInt()
    val kept = sorted.drop(cut).dropLast(cut).ifEmpty { sorted }
    return kept.sum() / kept.size
}

fun summariseComps(comps: List<Comp>): CompsSummary? {
    val prices = comps.map { it.price }.filter { it.isFinite() && it > 0 }
    if (prices.isEmpty()) return null
    return CompsSummary(
        count = prices.size,
        low = round2(quantile(prices, 0.1)),
        median = round2(median(prices)),
        high = round2(quantile(prices, 0.9)),
        mean = round2(trimmedMean(prices)),
        currency = comps.firstOrNull()?.currency ?: "USD",
    )
}

val CONDITION_MULTIPLIER: Map<Condition, Double> = mapOf(
    Condition.NEW to 1.15,
    Condition.LIKE_NEW to 1.0,
    Condition.GOOD to 0.92,
    Condition.FAIR to 0.75,
    Condition.POOR to 0.5,
    Condition.UNKNOWN to 0.92,
)

fun conditionAdjusted(price: Double, condition: Condition): Double =
    round2(price * CONDITION_MULTIPLIER.getValue(condition))

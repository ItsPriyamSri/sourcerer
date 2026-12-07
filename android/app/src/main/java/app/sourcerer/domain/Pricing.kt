package app.sourcerer.domain

fun evidenceConfidence(comps: CompsResult, id: Identification): Double {
    val summary = comps.summary
    val n = summary?.count ?: 0
    val spread = if (summary != null && summary.median > 0)
        (summary.high - summary.low) / summary.median else 1.0
    val fromCount = clamp(n / 20.0, 0.0, 1.0)
    val fromSpread = clamp(1 - spread, 0.0, 1.0)
    val fromId = if (id.confidence.isFinite()) clamp(id.confidence, 0.0, 1.0) else 0.25
    // Many tight comps cannot turn an uncertain identification into a confident BUY.
    return minOf(fromId, round2(0.45 * fromCount + 0.25 * fromSpread + 0.3 * fromId))
}

fun priceFromComps(comps: CompsResult, id: Identification): PriceEstimate {
    val summary = comps.summary
    if (summary != null && summary.count > 0) {
        val base = conditionAdjusted(summary.median, id.condition)
        val spread = if (summary.median > 0)
            clamp((summary.high - summary.low) / summary.median, 0.1, 0.8) else 0.4
        return PriceEstimate(
            expected = round2(base),
            low = round2(maxOf(1.0, base * (1 - spread / 2))),
            high = round2(base * (1 + spread / 2)),
            method = PriceMethod.COMPS_MEDIAN,
            confidence = evidenceConfidence(comps, id),
            note = "Condition-adjusted median of the market data we found.",
        )
    }
    return PriceEstimate(
        confidence = minOf(0.15, if (id.confidence.isFinite()) clamp(id.confidence, 0.0, 1.0) else 0.25),
        note = "No market data available. Prices are a guess until you have signal or sold history.",
    )
}

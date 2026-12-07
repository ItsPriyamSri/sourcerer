package app.sourcerer.domain

import java.util.Locale
import kotlin.math.abs

fun computeEconomics(buyPrice: Double, expectedResale: Double, cost: CostModel): Economics {
    val feesTotal = expectedResale * cost.platformFeePct + expectedResale * cost.paymentFeePct + cost.paymentFlat
    val netProceeds = expectedResale - feesTotal - cost.shippingCost - cost.suppliesCost
    val expectedProfit = netProceeds - buyPrice
    return Economics(
        buyPrice = round2(buyPrice),
        expectedResale = round2(expectedResale),
        netProceeds = round2(netProceeds),
        expectedProfit = round2(expectedProfit),
        multiple = if (buyPrice > 0) round2(netProceeds / buyPrice) else Double.POSITIVE_INFINITY,
        roi = if (buyPrice > 0) round2(expectedProfit / buyPrice) else Double.POSITIVE_INFINITY,
        feesTotal = round2(feesTotal),
    )
}

fun maxOfferFor(expectedResale: Double, cost: CostModel): Double {
    val economics = computeEconomics(0.0, expectedResale, cost)
    val multipleCeiling = economics.netProceeds / maxOf(1.0, cost.targetMultiple)
    val profitCeiling = economics.netProceeds - cost.minProfit
    return maxOf(0.0, round2(minOf(multipleCeiling, profitCeiling)))
}

fun decideVerdict(buyPrice: Double?, price: PriceEstimate, cost: CostModel): Verdict {
    val confidence = if (price.confidence.isFinite()) clamp(price.confidence, 0.0, 1.0) else 0.0
    if (!price.expected.isFinite() || price.expected <= 0) {
        return Verdict(VerdictLabel.UNKNOWN, 0.0, Double.POSITIVE_INFINITY, null,
            "No price evidence yet. Check sold listings before you buy.", confidence)
    }
    val maxOffer = maxOfferFor(price.expected, cost)
    if (buyPrice == null) {
        return Verdict(VerdictLabel.UNKNOWN, maxOffer, Double.POSITIVE_INFINITY, null,
            if (maxOffer > 0) "Pay at most ${formatMoney(maxOffer)}."
            else "No positive offer meets your profit and multiple targets.", confidence)
    }
    val economics = computeEconomics(buyPrice, price.expected, cost)
    val offerRatio = if (maxOffer > 0) round2(buyPrice / maxOffer) else Double.POSITIVE_INFINITY
    var label = when {
        maxOffer <= 0 || economics.expectedProfit < cost.minProfit -> VerdictLabel.PASS
        offerRatio <= 0.7 && confidence >= 0.5 -> VerdictLabel.BUY
        offerRatio <= 1.0 -> VerdictLabel.MAYBE
        else -> VerdictLabel.PASS
    }
    if (label == VerdictLabel.BUY && economics.expectedProfit < cost.minProfit * 1.5) {
        label = VerdictLabel.MAYBE
    }
    return Verdict(label, maxOffer, offerRatio, economics,
        verdictReason(label, buyPrice, maxOffer, economics.expectedProfit, cost, confidence), confidence)
}

private fun verdictReason(
    label: VerdictLabel, buyPrice: Double, maxOffer: Double, profit: Double, cost: CostModel, confidence: Double,
): String {
    // TS verdict copy intentionally uses compact dollars rather than formatMoney.
    fun money(n: Double) = "$" + numberText(if (abs(n) < 1000) jsRound(n * 100) / 100 else jsRound(n))
    if (maxOffer <= 0) return "No positive offer meets your profit and multiple targets after fees and shipping."
    return when (label) {
        VerdictLabel.BUY -> "At ${money(buyPrice)} you clear about ${money(profit)} after fees on ${cost.marketplace.name.lowercase(Locale.ROOT)}. Buy it."
        VerdictLabel.MAYBE -> if (confidence < 0.5)
            "The price works, but I am not sure what this item is. Offer ${money(maxOffer)} or less."
        else "Thin margin at ${money(buyPrice)}. Offer ${money(maxOffer)} to keep your ${numberText(cost.targetMultiple)}× target."
        VerdictLabel.PASS -> "You would need it at ${money(maxOffer)} or less. At ${money(buyPrice)} this is someone else's flip."
        VerdictLabel.UNKNOWN -> "No price evidence yet. Check sold listings before you buy."
    }
}

fun portfolioStats(items: List<PortfolioRow>): PortfolioStats {
    val spent = items.sumOf { it.buyPrice ?: 0.0 }
    val sold = items.filter { it.status == ItemStatus.SOLD }
    val revenue = sold.sumOf { it.soldFor ?: 0.0 }
    val costOfSold = sold.sumOf { it.buyPrice ?: 0.0 }
    val unrealised = items.filter { it.status == ItemStatus.BOUGHT || it.status == ItemStatus.LISTED }
        .sumOf { maxOf(0.0, it.economics?.expectedProfit ?: 0.0) }
    return PortfolioStats(items.size, round2(spent), sold.size, round2(revenue),
        round2(revenue - costOfSold), round2(unrealised),
        if (items.isEmpty()) 0.0 else round2(sold.size.toDouble() / items.size))
}

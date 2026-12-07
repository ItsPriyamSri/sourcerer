package app.sourcerer.domain

const val DEFAULT_TARGET_MULTIPLE = 3.0
const val DEFAULT_MIN_PROFIT = 10.0

val MARKETPLACE_DEFAULTS: Map<MarketplaceId, CostModel> = mapOf(
    MarketplaceId.EBAY to CostModel(MarketplaceId.EBAY, 0.136, 0.0, 0.3, 8.0, 1.0),
    MarketplaceId.MERCARI to CostModel(MarketplaceId.MERCARI, 0.1, 0.029, 0.5, 7.5, 1.0),
    MarketplaceId.POSHMARK to CostModel(MarketplaceId.POSHMARK, 0.2, 0.0, 0.0, 7.97, 0.0),
    MarketplaceId.DEPOP to CostModel(MarketplaceId.DEPOP, 0.1, 0.039, 0.45, 6.0, 0.5),
    MarketplaceId.ETSY to CostModel(MarketplaceId.ETSY, 0.065, 0.03, 0.25, 6.0, 1.0),
    MarketplaceId.FACEBOOK to CostModel(MarketplaceId.FACEBOOK, 0.0, 0.0, 0.0, 0.0, 0.0),
)

val MARKETPLACE_LABELS: Map<MarketplaceId, String> = mapOf(
    MarketplaceId.EBAY to "eBay",
    MarketplaceId.MERCARI to "Mercari",
    MarketplaceId.POSHMARK to "Poshmark",
    MarketplaceId.DEPOP to "Depop",
    MarketplaceId.ETSY to "Etsy",
    MarketplaceId.FACEBOOK to "Facebook Marketplace",
)

fun defaultCostModel(m: MarketplaceId = MarketplaceId.EBAY): CostModel = MARKETPLACE_DEFAULTS.getValue(m)

fun mergeCostModel(base: CostModel = defaultCostModel(), overrides: CostModel.() -> CostModel): CostModel {
    val next = base.overrides()
    // Keep the TS clamps exactly; paymentFlat is deliberately not clamped there.
    return next.copy(
        platformFeePct = clamp(next.platformFeePct, 0.0, 0.6),
        paymentFeePct = clamp(next.paymentFeePct, 0.0, 0.15),
        shippingCost = maxOf(0.0, next.shippingCost),
        suppliesCost = maxOf(0.0, next.suppliesCost),
        targetMultiple = clamp(next.targetMultiple, 1.0, 20.0),
        minProfit = maxOf(0.0, next.minProfit),
    )
}

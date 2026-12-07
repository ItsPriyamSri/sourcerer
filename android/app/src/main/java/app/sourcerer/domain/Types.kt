package app.sourcerer.domain

import kotlinx.serialization.Serializable

@Serializable enum class Condition { NEW, LIKE_NEW, GOOD, FAIR, POOR, UNKNOWN }
@Serializable enum class MarketplaceId { EBAY, MERCARI, POSHMARK, DEPOP, ETSY, FACEBOOK }
@Serializable enum class VerdictLabel { BUY, MAYBE, PASS, UNKNOWN }
@Serializable enum class DataSource { LOCAL_HISTORY, MANUAL, ESTIMATE }
@Serializable enum class PriceMethod { COMPS_MEDIAN, HEURISTIC }
@Serializable enum class ItemStatus { SOURCED, BOUGHT, LISTED, SOLD, PASSED }
@Serializable enum class HistorySource { APP, CSV }
@Serializable enum class CompKind { SOLD, ASKING }
@Serializable enum class Locality { DEVICE }

@Serializable
data class Identification(
    val title: String = "Unidentified item",
    val brand: String? = null,
    val category: String = "unknown",
    val attributes: Map<String, String> = emptyMap(),
    val condition: Condition = Condition.UNKNOWN,
    val keywords: List<String> = emptyList(),
    val confidence: Double = 0.25,
    val caveats: List<String> = emptyList(),
)

@Serializable
data class Comp(
    val title: String,
    val price: Double,
    val currency: String = "USD",
    val soldAt: Long? = null,
    val kind: CompKind = CompKind.SOLD,
    val source: DataSource = DataSource.MANUAL,
)

@Serializable
data class CompsSummary(
    val count: Int,
    val low: Double,
    val median: Double,
    val high: Double,
    val mean: Double,
    val currency: String = "USD",
)

@Serializable
data class CompsResult(
    val comps: List<Comp> = emptyList(),
    val summary: CompsSummary? = null,
    val source: DataSource = DataSource.ESTIMATE,
    val basis: String = "No price evidence yet. Check sold listings before you buy.",
    val queriedAt: Long = 0,
    val queryUsed: String? = null,
)

@Serializable
data class PriceEstimate(
    val expected: Double = 0.0,
    val low: Double = 0.0,
    val high: Double = 0.0,
    val method: PriceMethod = PriceMethod.HEURISTIC,
    val confidence: Double = 0.15,
    val note: String? = null,
)

@Serializable
data class CostModel(
    val marketplace: MarketplaceId = MarketplaceId.EBAY,
    val platformFeePct: Double = 0.136,
    val paymentFeePct: Double = 0.0,
    val paymentFlat: Double = 0.3,
    val shippingCost: Double = 8.0,
    val suppliesCost: Double = 1.0,
    val targetMultiple: Double = DEFAULT_TARGET_MULTIPLE,
    val minProfit: Double = DEFAULT_MIN_PROFIT,
)

@Serializable
data class Economics(
    val buyPrice: Double,
    val expectedResale: Double,
    val netProceeds: Double,
    val expectedProfit: Double,
    val multiple: Double,
    val roi: Double,
    val feesTotal: Double,
)

@Serializable
data class Verdict(
    val label: VerdictLabel,
    val maxOffer: Double,
    val offerRatio: Double,
    val economics: Economics?,
    val reason: String,
    val confidence: Double,
)

@Serializable
data class ListingDraft(
    val title: String,
    val description: String,
    val price: Double,
    val category: String? = null,
    val keywords: List<String> = emptyList(),
    val tips: List<String> = emptyList(),
    val generatedBy: String = "on-device",
    val generatedAt: Long = 0,
)

@Serializable
data class RanLogEntry(
    val step: String,
    val provider: String,
    val locality: Locality = Locality.DEVICE,
    val ms: Long = 0,
    val ok: Boolean = true,
    val detail: String? = null,
)

@Serializable
data class Item(
    val id: String,
    val createdAt: Long,
    val photoPath: String? = null,
    val note: String? = null,
    val identification: Identification = Identification(),
    val comps: CompsResult = CompsResult(),
    val price: PriceEstimate = PriceEstimate(),
    val verdict: Verdict? = null,
    val cost: CostModel = defaultCostModel(),
    val buyPrice: Double? = null,
    val listing: ListingDraft? = null,
    val status: ItemStatus = ItemStatus.SOURCED,
    val soldFor: Double? = null,
    val soldAt: Long? = null,
    val ran: List<RanLogEntry> = emptyList(),
)

@Serializable
data class SoldRow(
    val title: String,
    val category: String = "",
    val price: Double,
    val soldAt: Long? = null,
    val source: HistorySource = HistorySource.CSV,
)

@Serializable
data class PortfolioRow(
    val status: ItemStatus,
    val buyPrice: Double? = null,
    val soldFor: Double? = null,
    val economics: Economics? = null,
)

@Serializable
data class PortfolioStats(
    val itemCount: Int,
    val spent: Double,
    val soldCount: Int,
    val revenue: Double,
    val realisedProfit: Double,
    val unrealisedProfit: Double,
    val sellThrough: Double,
)

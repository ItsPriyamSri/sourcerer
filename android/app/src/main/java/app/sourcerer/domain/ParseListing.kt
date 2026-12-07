package app.sourcerer.domain

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

fun parseListing(raw: String, fallbackPrice: Double): ListingDraft? {
    val obj = extractJson(raw) ?: return null
    val title = obj["title"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val description = obj["description"].stringOrNull()?.trim().orEmpty()
    val price = (obj["price"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it > 0 }
        ?: fallbackPrice
    return ListingDraft(
        title = title.take(80),
        description = description,
        price = price,
        category = obj["category"].stringOrNull(),
        keywords = obj["keywords"].strings(),
        tips = obj["tips"].strings(),
    )
}

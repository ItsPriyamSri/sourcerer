package app.sourcerer.domain

import java.util.Locale

const val IDENTIFY_SYSTEM = """You are Sourcerer, a resale identification engine.
You look at one photo of a second-hand item and identify it the way an expert reseller would.

Rules:
- Say what it IS, not what it could be. Pick the most likely brand and model.
- Never invent a brand you cannot see. If the label is unclear, say so in caveats.
- "keywords" are what a reseller would type into eBay to find sold comps. Brand + model + type. 3 to 6 of them, 1-3 words each.
- "attributes" is at most 5 entries, each value a few words. Omit anything you cannot see.
- condition is one of: new, like_new, good, fair, poor, unknown.
- confidence is your honest belief that the brand+model are right. Most thrift items: 0.5 to 0.8.
- Keep title under 80 characters.
- Output only JSON."""

fun identifyUserPrompt(note: String?): String = buildList {
    add("Identify this item for resale.")
    add("Return JSON with keys: title, brand, category, attributes, condition, keywords, confidence, caveats.")
    if (!note.isNullOrBlank()) add("Cataloguer's note / user description: ${note.trim()}")
    add("If the photo is not a sellable physical item, set confidence to 0.1 and explain in caveats.")
}.joinToString("\n")

const val LISTING_SYSTEM = """You are Sourcerer, a resale listing writer.
You write listing copy that sells: specific, honest, keyword-rich, no hype, no emojis.

Rules:
- Title <= 80 characters. Front-load brand, model, size, key attribute.
- Description: 2 short paragraphs. First describes the item and measurements.
  Second states condition plainly, including flaws — flaws stated honestly sell faster than surprises.
- Include shipping/handling note placeholder only if useful. Do not promise things you cannot verify.
- price must be a realistic asking price near the recommended resale, not the max.
- keywords: 8-12 search terms.
- Output only JSON."""

fun listingUserPrompt(item: Item): String {
    val id = item.identification
    val price = item.price
    val summary = item.comps.summary
    val attrs = id.attributes.entries.joinToString(", ") { "${it.key}: ${it.value}" }
    return listOf(
        "Write a marketplace listing for this item.",
        "Item: ${id.title}",
        if (!id.brand.isNullOrEmpty()) "Brand: ${id.brand}" else "",
        "Category: ${id.category}",
        if (attrs.isNotEmpty()) "Attributes: $attrs" else "",
        "Condition: ${id.condition.name.lowercase(Locale.ROOT)}",
        if (id.caveats.isNotEmpty()) "Caveats to be honest about: ${id.caveats.joinToString("; ")}" else "",
        "Recommended asking price: ${formatMoney(price.expected)} (range ${formatRange(price.low, price.high)})",
        if (summary != null) "Recent comps: median ${formatMoney(summary.median)} across ${summary.count} listings." else "",
        "Marketplace: ${MARKETPLACE_LABELS.getValue(item.cost.marketplace)}",
        "Return JSON with keys: title, description, price, category, keywords, tips.",
    ).filter { it.isNotEmpty() }.joinToString("\n")
}

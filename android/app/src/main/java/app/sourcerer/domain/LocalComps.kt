package app.sourcerer.domain

import java.util.Locale

const val MIN_COMP_TOKENS = 2

fun compsQueryFor(id: Identification): String {
    val keywords = id.keywords.take(3).joinToString(" ")
    return listOfNotNull(id.brand?.trim(), keywords.ifEmpty { id.title })
        .filter { it.isNotEmpty() }.joinToString(" ")
        .replace(Regex("\\s+"), " ").trim().take(120)
}

fun localComps(id: Identification, history: List<SoldRow>, minTokens: Int = MIN_COMP_TOKENS): CompsResult {
    val tokens = listOfNotNull(id.brand, id.category).plus(id.keywords)
        .filter { it.isNotEmpty() }.flatMap { it.lowercase(Locale.ROOT).split(Regex("\\s+")) }.toSet()
    val comps = history.map { row ->
        val hay = "${row.title} ${row.category}".lowercase(Locale.ROOT)
        row to tokens.count { it.length > 2 && hay.contains(it) }
    }.filter { it.second >= minTokens }.sortedByDescending { it.second }.take(25).map { (row, _) ->
        Comp(title = row.title, price = row.price, soldAt = row.soldAt, source = DataSource.LOCAL_HISTORY)
    }
    val summary = summariseComps(comps)
    return CompsResult(
        comps = comps,
        summary = summary,
        source = DataSource.LOCAL_HISTORY,
        basis = if (summary != null)
            "${summary.count} similar items you have already sold. Real realised prices, on this device."
        else "Nothing similar in your sold history yet.",
        queryUsed = compsQueryFor(id),
    )
}

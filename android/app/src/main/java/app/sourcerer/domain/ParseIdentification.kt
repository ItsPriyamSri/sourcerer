package app.sourcerer.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale

/** Accept model prose/fences around an object; never throw for malformed output. */
fun extractJson(text: String): JsonObject? {
    val trimmed = text.trim()
    val fenced = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(trimmed)
    val candidate = fenced?.groupValues?.get(1) ?: trimmed
    // Do not accidentally accept an object nested in a top-level array.
    val start = candidate.indexOfFirst { it == '{' || it == '[' }
    if (start < 0 || candidate[start] != '{') return null
    val end = candidate.lastIndexOf('}')
    if (end <= start) return null
    return runCatching { Json.parseToJsonElement(candidate.substring(start, end + 1)) as? JsonObject }.getOrNull()
}

internal fun JsonElement?.stringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement?.strings(): List<String> =
    (this as? JsonArray)?.mapNotNull { it.stringOrNull() } ?: emptyList()

fun parseIdentification(raw: String, note: String?): Identification {
    fun backfill(id: Identification): Identification {
        if (id.keywords.isNotEmpty()) return id
        return id.copy(keywords = listOfNotNull(id.brand, id.category, id.title)
            .filter { it.isNotBlank() }.joinToString(" ").split(Regex("\\s+")).take(4))
    }
    fun fallback(): Identification = backfill(Identification(
        title = raw.trim().take(80).ifEmpty { note?.trim()?.take(80)?.ifEmpty { null } ?: "Unidentified item" },
        confidence = 0.25,
    ))
    val obj = extractJson(raw) ?: return fallback()
    val title = obj["title"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return fallback()
    // Broken containers are not a credible identification, even if confidence says 1.
    val malformed = listOf("keywords", "caveats").any { key ->
        val value = obj[key]
        value != null && value != JsonNull &&
            (value !is JsonArray || value.any { it.stringOrNull() == null })
    } || obj["attributes"].let { it != null && it != JsonNull && it !is JsonObject } ||
        listOf("brand", "category", "condition").any { key ->
            val value = obj[key]
            value != null && value != JsonNull && value.stringOrNull() == null
        }
    if (malformed) return fallback()
    val confidence = (obj["confidence"] as? JsonPrimitive)?.takeUnless { it.isString }
        ?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.25
    val attributes = (obj["attributes"] as? JsonObject)?.mapNotNull { (key, value) ->
        if (value == JsonNull) null else key to (value.stringOrNull() ?: value.toString())
    }?.toMap() ?: emptyMap()
    return backfill(Identification(
        title = title,
        brand = obj["brand"].stringOrNull(),
        category = obj["category"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown",
        attributes = attributes,
        condition = Condition.entries.firstOrNull {
            it.name.lowercase(Locale.ROOT) == obj["condition"].stringOrNull()
        } ?: Condition.UNKNOWN,
        keywords = obj["keywords"].strings().filter { it.isNotBlank() },
        confidence = clamp(confidence, 0.0, 1.0),
        caveats = obj["caveats"].strings(),
    ))
}

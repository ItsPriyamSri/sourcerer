package app.sourcerer.domain

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

@Serializable
data class SoldCsvResult(val rows: List<SoldRow>, val skipped: Int)

fun parseSoldCsv(text: String): SoldCsvResult {
    val records = csvRecords(text.removePrefix("\uFEFF"))
    require(records.isNotEmpty()) { "CSV requires a header with title and price columns." }
    val header = records.first().map { it.trim().lowercase(Locale.ROOT) }
    val titleIndex = header.indexOfFirst { it == "title" || it == "item title" }
    val priceIndex = header.indexOfFirst { it == "price" || it == "sold for" || it == "total" }
    val dateIndex = header.indexOfFirst { it == "date" || it == "sold date" || it == "sale date" }
    val categoryIndex = header.indexOf("category")
    require(titleIndex >= 0 && priceIndex >= 0) { "CSV requires title (or item title) and price (or sold for/total) columns." }
    var skipped = 0
    val rows = records.drop(1).mapNotNull { fields ->
        val title = fields.getOrNull(titleIndex)?.trim().orEmpty()
        val price = fields.getOrNull(priceIndex)?.replace(Regex("[\\p{Sc},\\s]"), "")?.toDoubleOrNull()
        if (title.isEmpty() || price == null || !price.isFinite() || price <= 0) {
            skipped++
            null
        } else SoldRow(
            title = title,
            category = fields.getOrNull(categoryIndex)?.trim().orEmpty(),
            price = price,
            soldAt = fields.getOrNull(dateIndex)?.trim()?.let(::parseSoldDate),
        )
    }
    return SoldCsvResult(rows, skipped)
}

/** RFC-style quoted fields, including CRLF, embedded newlines and doubled quotes. */
private fun csvRecords(text: String): List<List<String>> {
    val records = mutableListOf<List<String>>()
    var fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var closedQuote = false
    var recordStarted = false
    var i = 0
    fun endField() {
        fields.add(field.toString())
        field.setLength(0)
        closedQuote = false
    }
    fun endRecord() {
        endField()
        // Ignore truly blank lines, but count explicit empty records such as ",".
        if (recordStarted) records.add(fields)
        fields = mutableListOf()
        recordStarted = false
    }
    while (i < text.length) {
        val c = text[i]
        if (quoted) {
            if (c == '"') {
                if (i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"')
                    i++
                } else {
                    quoted = false
                    closedQuote = true
                }
            } else field.append(c)
        } else when (c) {
            '"' -> {
                require(!closedQuote && field.isBlank()) { "Unexpected quote in CSV field." }
                field.setLength(0)
                quoted = true
                recordStarted = true
            }
            ',' -> {
                endField()
                recordStarted = true
            }
            '\r', '\n' -> {
                endRecord()
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
            }
            else -> {
                require(!closedQuote || c.isWhitespace()) { "Unexpected text after quoted CSV field." }
                if (!closedQuote) field.append(c)
                if (!c.isWhitespace()) recordStarted = true
            }
        }
        i++
    }
    require(!quoted) { "Unterminated quoted CSV field." }
    if (recordStarted) endRecord()
    return records
}

private fun parseSoldDate(value: String): Long? {
    if (value.isBlank()) return null
    runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()?.let { return it }
    runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
    runCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()?.let { return it }
    val formats = listOf(DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("M/d/uuuu", Locale.US).withResolverStyle(ResolverStyle.STRICT))
    return formats.firstNotNullOfOrNull { format ->
        runCatching { LocalDate.parse(value, format).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }
}

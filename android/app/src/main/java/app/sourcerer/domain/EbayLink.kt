package app.sourcerer.domain

import java.net.URLEncoder

fun ebaySoldSearchUrl(keywords: List<String>): String =
    "https://www.ebay.com/sch/i.html?_nkw=" +
        URLEncoder.encode(keywords.take(3).joinToString(" "), "UTF-8") +
        "&LH_Sold=1&LH_Complete=1"

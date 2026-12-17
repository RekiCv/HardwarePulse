package com.hardwarepulse

import android.net.Uri
import java.util.Locale

object LinkCleaner {
    private val trackingKeys = setOf("fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid")

    fun cleanSharedText(input: String): String {
        val match = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE).find(input)
            ?: return input.trim()
        val candidate = match.value.trimEnd('.', ',', ';', ')', ']', '}', '!', '?')
        val cleaned = cleanUrl(candidate)
        return input.replace(match.value, cleaned)
    }

    private fun cleanUrl(url: String): String {
        val uri = Uri.parse(url)
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return url
        val query = uri.encodedQuery ?: return url
        val kept = query.split('&').filter { parameter ->
            if (parameter.isEmpty()) return@filter false
            val encodedKey = parameter.substringBefore('=').replace("+", "%20")
            val key = Uri.decode(encodedKey).lowercase(Locale.ROOT)
            !key.startsWith("utm_") && key !in trackingKeys
        }
        return uri.buildUpon()
            .encodedQuery(kept.takeIf { it.isNotEmpty() }?.joinToString("&"))
            .build()
            .toString()
    }
}

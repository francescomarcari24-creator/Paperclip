package com.project.paperclip.util

import java.net.URI
import java.util.Locale

object LinkUrls {

    /** Query parameters that only track where a click came from: the page is the same without them. */
    private val TRACKING_PARAMS = setOf("fbclid", "gclid", "igshid", "mc_cid", "mc_eid", "ref_src", "si")

    /**
     * Key under which two URLs of the same page match: scheme, "www.", a trailing slash, the
     * fragment and tracking parameters (utm_*, fbclid…) don't count, nor the host's case.
     * Null for blank input.
     */
    fun normalize(url: String?): String? {
        val trimmed = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull()
            ?: return trimmed.lowercase(Locale.ROOT).removeSuffix("/")
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return trimmed.lowercase(Locale.ROOT)
        val path = uri.rawPath.orEmpty().removeSuffix("/")
        val query = uri.rawQuery
            ?.split('&')
            ?.filter { param ->
                val name = param.substringBefore('=').lowercase(Locale.ROOT)
                name.isNotEmpty() && !name.startsWith("utm_") && name !in TRACKING_PARAMS
            }
            ?.sorted()
            ?.joinToString("&")
            ?.takeIf { it.isNotEmpty() }
        val port = if (uri.port == -1) "" else ":${uri.port}"
        return host + port + path + (query?.let { "?$it" } ?: "")
    }

    fun samePage(a: String?, b: String?): Boolean {
        val keyA = normalize(a) ?: return false
        return keyA == normalize(b)
    }
}

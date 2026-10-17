package com.project.paperclip.util

import android.content.Context
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.net.toUri
import java.io.ByteArrayInputStream

/**
 * Blocks ads in the in-app web viewer: requests to the blocked domains (and their subdomains) get
 * an empty response, and [COSMETIC_CSS] hides the ad slots left empty.
 *
 * Blocked domains = the hand-picked section of `assets/adblock_hosts.txt` + the upstream list,
 * taken from the copy downloaded by [AdBlockListUpdater] if there is one, else from the asset.
 */
object AdBlocker {

    private const val TAG = "AdBlocker"
    private const val HOSTS_FILE = "adblock_hosts.txt"
    private const val UPSTREAM_SECTION = "# ---- StevenBlack/hosts ----"

    @Volatile
    private var hosts: Set<String>? = null

    /** Reads the host lists once; call off the main thread (shouldInterceptRequest already is). */
    private fun hosts(context: Context): Set<String> =
        hosts ?: synchronized(this) {
            hosts ?: loadHosts(context).also { hosts = it }
        }

    private fun loadHosts(context: Context): Set<String> {
        val result = HashSet<String>()
        val downloaded = AdBlockListUpdater.downloadedListFile(context).takeIf { it.isFile && it.length() > 0 }
        runCatching {
            context.assets.open(HOSTS_FILE).bufferedReader().useLines { lines ->
                var inUpstream = false
                for (line in lines) {
                    if (line.trim() == UPSTREAM_SECTION) inUpstream = true
                    // The bundled upstream section is only a fallback for the downloaded list
                    if (inUpstream && downloaded != null) break
                    domainOf(line)?.let(result::add)
                }
            }
        }
        downloaded?.let { file ->
            runCatching { file.bufferedReader().useLines { lines -> lines.mapNotNullTo(result, ::domainOf) } }
        }
        return result
    }

    private fun domainOf(line: String): String? =
        line.substringBefore('#').trim().lowercase().takeIf { it.isNotEmpty() }

    /** Drops the cached list, so the next request reads the newly downloaded one. */
    fun reload() {
        hosts = null
    }

    /** True if [url]'s host, or any of its parent domains, is in the block list. */
    fun isAdUrl(context: Context, url: String?): Boolean {
        val host = url?.let { runCatching { it.toUri().host }.getOrNull() }?.lowercase() ?: return false
        return isBlockedHost(host, hosts(context))
    }

    /** True if [host] or one of its parent domains (never the bare top-level domain) is in [blocked]. */
    internal fun isBlockedHost(host: String, blocked: Set<String>): Boolean {
        var domain: String = host
        while (true) {
            if (domain in blocked) return true
            val dot = domain.indexOf('.')
            // Stop at the top-level domain: "com" alone is never a match
            if (dot < 0 || domain.indexOf('.', dot + 1) < 0) return false
            domain = domain.substring(dot + 1)
        }
    }

    /**
     * For WebViewClient.shouldInterceptRequest: an empty response for ad requests, null to let
     * the request through. The page itself is never blocked, even if saved from an ad domain.
     */
    fun intercept(context: Context, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame || !isAdUrl(context, request.url.toString())) return null
        Log.d(TAG, "Bloccato: ${request.url.host}")
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    /** Selectors of common ad slots; kept specific so they don't hide regular page content. */
    private const val COSMETIC_CSS =
        "ins.adsbygoogle, .adsbygoogle, [id^='google_ads_'], [id^='div-gpt-ad'], " +
            "[data-ad-slot], [data-ad-unit], [data-google-query-id], " +
            "iframe[src*='doubleclick.net'], iframe[src*='googlesyndication.com'], " +
            "iframe[id^='google_ads_iframe'], [id^='taboola-'], .trc_related_container, " +
            ".OUTBRAIN, [data-widget-id^='AR_'], .ad-banner, .ad-container, .ad-slot, " +
            ".advertisement, .sponsored-content, #ad-banner, #ad-container" +
            " { display: none !important; }"

    /** Adds the cosmetic style sheet to the page once; run from onPageCommitVisible/onPageFinished. */
    val cosmeticScript: String = """
        (function() {
            if (document.getElementById('paperclip-adblock')) return;
            var style = document.createElement('style');
            style.id = 'paperclip-adblock';
            style.textContent = "$COSMETIC_CSS";
            (document.head || document.documentElement).appendChild(style);
        })();
    """.trimIndent()
}

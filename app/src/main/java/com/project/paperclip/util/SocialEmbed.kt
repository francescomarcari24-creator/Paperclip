package com.project.paperclip.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Official embed players of TikTok and Instagram: they show only the post (video, photo, carousel)
 * instead of the whole mobile site with its banners and login prompts.
 */
object SocialEmbed {

    private val TIKTOK_VIDEO = Regex("""tiktok\.com/@[^/]+/video/(\d+)""")
    private val TIKTOK_EMBED = Regex("""tiktok\.com/(?:player/v1|embed(?:/v2)?)/(\d+)""")
    private val INSTAGRAM_POST = Regex("""instagram\.com/(?:[^/?#]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]+)""")

    fun isSocialLink(url: String?): Boolean {
        val lower = url?.lowercase() ?: return false
        return "tiktok.com" in lower || "instagram.com" in lower
    }

    /** Instagram reels and every TikTok link are videos; Instagram posts may be photos. */
    fun isVideo(url: String?): Boolean {
        val lower = url?.lowercase() ?: return false
        return "tiktok.com" in lower || Regex("""instagram\.com/(?:[^/?#]+/)?(reel|reels|tv)/""").containsMatchIn(lower)
    }

    /**
     * Embed page for a TikTok or Instagram link, or null when it isn't one or can't be resolved.
     * Share links (vm.tiktok.com, instagram.com/share/…) are followed to the post first: needs network.
     */
    suspend fun embedUrl(url: String): String? {
        if (!isSocialLink(url)) return null
        embedUrlFor(url)?.let { return it }
        // Short or share link: the post's address is behind one or more redirects
        val resolved = withContext(Dispatchers.IO) { runCatching { followRedirects(url) }.getOrNull() }
        return resolved?.let(::embedUrlFor)
    }

    /** Embed page for a full post address, without network. */
    fun embedUrlFor(url: String): String? {
        TIKTOK_VIDEO.find(url)?.let { return tiktokPlayer(it.groupValues[1]) }
        TIKTOK_EMBED.find(url)?.let { return tiktokPlayer(it.groupValues[1]) }
        INSTAGRAM_POST.find(url)?.let { match ->
            val kind = if (match.groupValues[1] == "p") "p" else "reel"
            return "https://www.instagram.com/$kind/${match.groupValues[2]}/embed/captioned/"
        }
        return null
    }

    private fun tiktokPlayer(id: String) =
        "https://www.tiktok.com/player/v1/$id?autoplay=1&loop=1&rel=0&native_context_menu=0"

    /** Follows HTTP redirects by hand (they cross hosts, e.g. vm.tiktok.com → www.tiktok.com). */
    private fun followRedirects(start: String): String {
        var current = start
        repeat(MAX_REDIRECTS) {
            if (embedUrlFor(current) != null) return current
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val location = connection.getHeaderField("Location")
                if (connection.responseCode !in 300..399 || location == null) return current
                current = URI(current).resolve(location).toString()
            } finally {
                connection.disconnect()
            }
        }
        return current
    }

    private const val MAX_REDIRECTS = 5
    private const val TIMEOUT_MS = 8_000
    // A mobile browser: with an unknown agent some share links answer with an app-install page
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
}

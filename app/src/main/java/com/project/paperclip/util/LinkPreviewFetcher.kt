package com.project.paperclip.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URI
import java.util.regex.Pattern

data class LinkMetadata(
    val url: String,
    val title: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val domain: String
)

object LinkPreviewFetcher {

    private val URL_PATTERN = Pattern.compile(
        "https?://(www\\.)?[-a-zA-Z0-9@:%._+~#=]{1,256}\\.[a-zA-Z0-9()]{1,6}\\b([-a-zA-Z0-9()@:%_+.~#?&/=]*)"
    )

    fun extractUrl(text: String): String? {
        val matcher = URL_PATTERN.matcher(text)
        return if (matcher.find()) {
            matcher.group(0)
        } else null
    }

    suspend fun fetchMetadata(url: String): LinkMetadata = withContext(Dispatchers.IO) {
        val cleanUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
            "https://$url"
        } else url

        val domain = try {
            val uri = URI(cleanUrl)
            uri.host ?: cleanUrl
        } catch (_: Exception) {
            cleanUrl
        }

        try {
            val doc = Jsoup.connect(cleanUrl)
                .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .timeout(5000)
                .get()

            val ogTitle = doc.select("meta[property=og:title]").attr("content").takeIf { it.isNotBlank() }
            val twitterTitle = doc.select("meta[name=twitter:title]").attr("content").takeIf { it.isNotBlank() }
            val pageTitle = doc.title().takeIf { it.isNotBlank() }
            val title = ogTitle ?: twitterTitle ?: pageTitle ?: domain

            val ogDesc = doc.select("meta[property=og:description]").attr("content").takeIf { it.isNotBlank() }
            val metaDesc = doc.select("meta[name=description]").attr("content").takeIf { it.isNotBlank() }
            val description = ogDesc ?: metaDesc

            var rawImg = doc.select("meta[property=og:image]").attr("content").takeIf { it.isNotBlank() }
            if (rawImg.isNullOrBlank()) {
                rawImg = doc.select("meta[name=twitter:image]").attr("content").takeIf { it.isNotBlank() }
            }

            var finalImageUrl: String? = rawImg
            val imgStr = rawImg
            if (!imgStr.isNullOrBlank() && !imgStr.startsWith("http")) {
                finalImageUrl = try {
                    val baseUri = URI(cleanUrl)
                    baseUri.resolve(imgStr).toString()
                } catch (_: Exception) {
                    null
                }
            }

            LinkMetadata(
                url = cleanUrl,
                title = title,
                description = description,
                imageUrl = finalImageUrl,
                domain = domain
            )
        } catch (_: Exception) {
            LinkMetadata(
                url = cleanUrl,
                title = domain,
                description = null,
                imageUrl = null,
                domain = domain
            )
        }
    }
}

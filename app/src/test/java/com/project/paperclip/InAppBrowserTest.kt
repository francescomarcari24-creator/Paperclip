package com.project.paperclip

import com.project.paperclip.util.AdBlockListUpdater
import com.project.paperclip.util.AdBlocker
import com.project.paperclip.util.ReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppBrowserTest {

    private val blocked = setOf("doubleclick.net", "ads.example.com")

    @Test
    fun blocksListedDomainsAndTheirSubdomains() {
        assertTrue(AdBlocker.isBlockedHost("doubleclick.net", blocked))
        assertTrue(AdBlocker.isBlockedHost("securepubads.g.doubleclick.net", blocked))
        assertTrue(AdBlocker.isBlockedHost("cdn.ads.example.com", blocked))
    }

    @Test
    fun doesNotBlockLookalikeOrParentDomains() {
        // Same suffix but a different domain
        assertFalse(AdBlocker.isBlockedHost("notdoubleclick.net", blocked))
        // A blocked subdomain must not block its parent site
        assertFalse(AdBlocker.isBlockedHost("example.com", blocked))
        assertFalse(AdBlocker.isBlockedHost("www.example.com", blocked))
    }

    @Test
    fun neverMatchesOnTheBareTopLevelDomain() {
        assertFalse(AdBlocker.isBlockedHost("example.com", setOf("com")))
        assertFalse(AdBlocker.isBlockedHost("localhost", emptySet()))
    }

    @Test
    fun parsesHostsFileEntries() {
        assertEquals("ads.example.com", AdBlockListUpdater.parseHostsLine("0.0.0.0 ads.example.com"))
        assertEquals("ads.example.com", AdBlockListUpdater.parseHostsLine("127.0.0.1\tADS.Example.com."))
        assertEquals("tracker.net", AdBlockListUpdater.parseHostsLine("0.0.0.0 tracker.net # trailing comment"))
    }

    @Test
    fun skipsCommentsSystemEntriesAndInvalidLines() {
        assertNull(AdBlockListUpdater.parseHostsLine("# 0.0.0.0 commented.com"))
        assertNull(AdBlockListUpdater.parseHostsLine("127.0.0.1 localhost"))
        assertNull(AdBlockListUpdater.parseHostsLine("0.0.0.0 0.0.0.0"))
        assertNull(AdBlockListUpdater.parseHostsLine("::1 ip6-localhost"))
        assertNull(AdBlockListUpdater.parseHostsLine("0.0.0.0 not a domain"))
        assertNull(AdBlockListUpdater.parseHostsLine("0.0.0.0 bad_<script>.com"))
        assertNull(AdBlockListUpdater.parseHostsLine("1.2.3.4 redirect.example.com"))
        assertNull(AdBlockListUpdater.parseHostsLine(""))
    }

    @Test
    fun parsesReadabilityResult() {
        // evaluateJavascript returns the JSON string itself encoded as a JSON string
        val result = "\"{\\\"title\\\":\\\"Titolo\\\",\\\"byline\\\":\\\"Mario Rossi\\\",\\\"siteName\\\":null,\\\"content\\\":\\\"<p>Testo</p>\\\"}\""
        val article = ReaderMode.parseResult(result)
        assertNotNull(article)
        assertEquals("Titolo", article!!.title)
        assertEquals("Mario Rossi", article.byline)
        assertNull(article.siteName)
        assertEquals("<p>Testo</p>", article.content)
    }

    @Test
    fun noArticleWhenReadabilityFindsNothing() {
        assertNull(ReaderMode.parseResult("null"))
        assertNull(ReaderMode.parseResult(null))
        assertNull(ReaderMode.parseResult("\"not json\""))
    }

    @Test
    fun readerPageEscapesTitleAndKeepsArticleHtml() {
        val article = ReaderMode.Article(
            title = "<script>alert(1)</script> & co",
            byline = null,
            siteName = "Sito \"Test\"",
            content = "<p>Corpo</p>"
        )
        val html = ReaderMode.buildHtml(article, ReaderMode.Style(ReaderMode.Colors("#FFFFFF", "#000000", "#555555", "#0000FF")))
        assertTrue(html.contains("<h1>&lt;script&gt;alert(1)&lt;/script&gt; &amp; co</h1>"))
        assertTrue(html.contains("Sito &quot;Test&quot;"))
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("<p>Corpo</p>"))
    }
}

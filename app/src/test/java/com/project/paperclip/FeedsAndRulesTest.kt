package com.project.paperclip

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.feeds.RssFeeds
import com.project.paperclip.rules.AutoRule
import com.project.paperclip.rules.RuleAction
import com.project.paperclip.rules.RuleCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedsAndRulesTest {

    @Test
    fun parsesRss() {
        val feed = RssFeeds.parseFeed(
            """<?xml version="1.0"?><rss version="2.0"><channel><title>Blog</title>
               <item><title>Primo</title><link>https://a.com/1</link><guid>g1</guid><description>&lt;p&gt;Ciao &lt;b&gt;mondo&lt;/b&gt;&lt;/p&gt;</description></item>
               <item><title>Senza link</title></item>
               </channel></rss>"""
        )!!
        assertEquals("Blog", feed.title)
        assertEquals(1, feed.entries.size)
        assertEquals("g1", feed.entries[0].id)
        assertEquals("https://a.com/1", feed.entries[0].link)
        assertEquals("Ciao mondo", feed.entries[0].summary)
    }

    @Test
    fun parsesAtomAndRejectsHtml() {
        val feed = RssFeeds.parseFeed(
            """<feed xmlns="http://www.w3.org/2005/Atom"><title>Atom</title>
               <entry><id>tag:1</id><title>Uno</title><link rel="self" href="https://a.com/self"/><link href="https://a.com/uno"/></entry>
               </feed>"""
        )!!
        assertEquals("Atom", feed.title)
        assertEquals("https://a.com/uno", feed.entries.single().link)
        assertNull(RssFeeds.parseFeed("<!DOCTYPE html><html><body>no</body></html>"))
    }

    @Test
    fun rulesMatchByLinkTextAndType() {
        val link = ArchiveItem(title = "Video", itemType = ItemType.LINK, contentUrl = "https://www.YouTube.com/watch?v=1")
        val note = ArchiveItem(title = "Ricetta della nonna", itemType = ItemType.NOTE)
        val byLink = AutoRule(condition = RuleCondition.LINK_CONTAINS, value = "youtube.com", action = RuleAction.ADD_TAG, targetId = 1)
        val byText = AutoRule(condition = RuleCondition.TEXT_CONTAINS, value = "ricetta", action = RuleAction.ADD_TAG, targetId = 1)
        val byType = AutoRule(condition = RuleCondition.TYPE_IS, value = "NOTE", action = RuleAction.MOVE_TO_FOLDER, targetId = 2)
        assertTrue(byLink.matches(link))
        assertFalse(byLink.matches(note))
        assertTrue(byText.matches(note))
        assertTrue(byType.matches(note))
        assertFalse(byType.matches(link))
        assertFalse(byText.copy(value = " ").matches(note))
    }
}

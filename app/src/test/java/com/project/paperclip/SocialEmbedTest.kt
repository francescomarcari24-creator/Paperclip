package com.project.paperclip

import com.project.paperclip.util.SocialEmbed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialEmbedTest {

    private val tiktokPlayer = "https://www.tiktok.com/player/v1/7301234567890123456?autoplay=1&loop=1&rel=0&native_context_menu=0"

    @Test
    fun tiktokVideoLinkUsesOfficialPlayer() {
        assertEquals(tiktokPlayer, SocialEmbed.embedUrlFor("https://www.tiktok.com/@someone/video/7301234567890123456?is_from_webapp=1"))
        assertEquals(tiktokPlayer, SocialEmbed.embedUrlFor("https://m.tiktok.com/@some.one_2/video/7301234567890123456"))
        assertEquals(tiktokPlayer, SocialEmbed.embedUrlFor("https://www.tiktok.com/embed/v2/7301234567890123456"))
    }

    @Test
    fun tiktokShortLinkNeedsResolving() {
        assertNull(SocialEmbed.embedUrlFor("https://vm.tiktok.com/ZGdCH37WX/"))
        assertTrue(SocialEmbed.isSocialLink("https://vm.tiktok.com/ZGdCH37WX/"))
        assertTrue(SocialEmbed.isVideo("https://vm.tiktok.com/ZGdCH37WX/"))
    }

    @Test
    fun instagramPostsAndReels() {
        assertEquals(
            "https://www.instagram.com/p/C1a2B3c4D5e/embed/captioned/",
            SocialEmbed.embedUrlFor("https://www.instagram.com/p/C1a2B3c4D5e/?utm_source=ig_web_copy_link&igsh=abc")
        )
        assertEquals(
            "https://www.instagram.com/reel/C1a2B3c-D_e/embed/captioned/",
            SocialEmbed.embedUrlFor("https://www.instagram.com/reels/C1a2B3c-D_e/")
        )
        // Profile-prefixed links, as some share sheets produce
        assertEquals(
            "https://www.instagram.com/reel/C1a2B3c4D5e/embed/captioned/",
            SocialEmbed.embedUrlFor("https://www.instagram.com/someone/reel/C1a2B3c4D5e/")
        )
        assertTrue(SocialEmbed.isVideo("https://www.instagram.com/reel/C1a2B3c4D5e/"))
        assertFalse(SocialEmbed.isVideo("https://www.instagram.com/p/C1a2B3c4D5e/"))
    }

    @Test
    fun otherLinksAreNotSocial() {
        assertFalse(SocialEmbed.isSocialLink("https://www.youtube.com/watch?v=abc"))
        assertNull(SocialEmbed.embedUrlFor("https://www.instagram.com/someone/"))
    }
}

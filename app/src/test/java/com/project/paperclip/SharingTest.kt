package com.project.paperclip

import com.project.paperclip.sharing.SharePackage
import com.project.paperclip.sharing.SharedFolders
import com.project.paperclip.sharing.TrustedDevices
import com.project.paperclip.util.RichText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharingTest {

    @Test
    fun noteMarkdownBecomesEscapedHtml() {
        val html = RichText.toHtml("# Titolo\nRiga **forte** e *corsiva*\nseconda <riga>\n\n- uno\n- `due`\n> citazione")
        assertTrue(html.contains("<h3>Titolo</h3>"))
        assertTrue(html.contains("<p>Riga <strong>forte</strong> e <em>corsiva</em><br>seconda &lt;riga&gt;</p>"))
        assertTrue(html.contains("<ul>\n<li>uno</li>\n<li><code>due</code></li>\n</ul>"))
        assertTrue(html.contains("<blockquote>citazione</blockquote>"))
        assertFalse(html.contains("<riga>"))
    }

    @Test
    fun signatureDependsOnSecretAndMessage() {
        val secret = SharedFolders.newSecret()
        assertEquals(64, secret.length)
        val signature = SharedFolders.sign(secret, "GET /share/abc 1700000000000 device_1")
        assertEquals(signature, SharedFolders.sign(secret, "GET /share/abc 1700000000000 device_1"))
        assertNotEquals(signature, SharedFolders.sign(secret, "GET /share/abc 1700000000001 device_1"))
        assertNotEquals(signature, SharedFolders.sign(SharedFolders.newSecret(), "GET /share/abc 1700000000000 device_1"))
    }

    @Test
    fun pairingAgreesOnKeyAndCodeAndExposesAManInTheMiddle() {
        val requester = TrustedDevices.Pairing()
        val responder = TrustedDevices.Pairing()
        val onRequester = requester.derive(responder.publicKey, requester.publicKey, responder.publicKey)
        val onResponder = responder.derive(requester.publicKey, requester.publicKey, responder.publicKey)
        assertEquals(onRequester, onResponder)
        assertEquals(6, onRequester.code.length)

        // Someone in between answers each side with their own key: the codes no longer match
        val attacker = TrustedDevices.Pairing()
        val requesterSees = requester.derive(attacker.publicKey, requester.publicKey, attacker.publicKey)
        val responderSees = responder.derive(attacker.publicKey, attacker.publicKey, responder.publicKey)
        assertNotEquals(requesterSees.code, responderSees.code)
    }

    @Test
    fun shareFileNamesAreSafe() {
        assertEquals("Viaggio a Roma 2026", SharePackage.safeFileName("Viaggio a Roma: 2026"))
        assertEquals("a b", SharePackage.safeFileName("a/b"))
        assertEquals("Paperclip", SharePackage.safeFileName("  ?? "))
    }
}

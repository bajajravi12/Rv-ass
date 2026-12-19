package com.rvassistant.android

import com.rvassistant.android.security.RvSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RvSecurityPolicyTest {

    @Test
    fun resolvesAppsInEnglishHindiAndPackageName() {
        assertEquals("com.android.chrome", RvSecurityPolicy.resolveApp("Chrome")?.packageName)
        assertEquals("com.android.chrome", RvSecurityPolicy.resolveApp("क्रोम")?.packageName)
        assertEquals("org.telegram.messenger", RvSecurityPolicy.resolveApp("Telegram")?.packageName)
        assertEquals("org.telegram.messenger", RvSecurityPolicy.resolveApp("टेलीग्राम")?.packageName)
        assertEquals("com.whatsapp", RvSecurityPolicy.resolveApp("com.whatsapp")?.packageName)
        assertEquals("com.google.android.youtube", RvSecurityPolicy.resolveApp("यूट्यूब")?.packageName)
        assertEquals("com.instagram.android", RvSecurityPolicy.resolveApp("Instagram")?.packageName)
        assertEquals("com.google.android.gm", RvSecurityPolicy.resolveApp("Gmail")?.packageName)
        assertNull(RvSecurityPolicy.resolveApp("arbitrary_shell_binary"))
    }

    @Test
    fun enforcesHttpsAndBlocksPrivateHosts() {
        assertTrue(RvSecurityPolicy.validateHttpsUrl("https://rsmssb.rajasthan.gov.in/").first)
        assertFalse(RvSecurityPolicy.validateHttpsUrl("http://example.com").first)
        assertFalse(RvSecurityPolicy.validateHttpsUrl("javascript:alert(1)").first)
        assertFalse(RvSecurityPolicy.validateHttpsUrl("file:///etc/passwd").first)
        assertFalse(RvSecurityPolicy.validateHttpsUrl("https://localhost:3000").first)
        assertFalse(RvSecurityPolicy.validateHttpsUrl("https://192.168.1.5").first)
        // Loopback permitted strictly for local Termux backend config
        assertTrue(RvSecurityPolicy.validateHttpsUrl("http://127.0.0.1:3000", allowLoopbackForBackend = true).first)
    }

    @Test
    fun detectsSensitiveFieldsAndJoyridePasswordMasks() {
        assertTrue(RvSecurityPolicy.isSensitiveField("Enter OTP"))
        assertTrue(RvSecurityPolicy.isSensitiveField("UPI PIN"))
        assertTrue(RvSecurityPolicy.isSensitiveField("Account Password"))
        assertTrue(RvSecurityPolicy.isSensitiveField("Field", isPassword = false, inputType = 0x81))
        assertTrue(RvSecurityPolicy.isSensitiveField("Field", isPassword = false, inputType = 0x12))
        assertFalse(RvSecurityPolicy.isSensitiveField("Search videos"))

        assertEquals(
            "[REDACTED — sensitive field protected]",
            RvSecurityPolicy.redactValue("OTP code", "482910")
        )
        assertEquals(
            "Rajasthan JEN syllabus",
            RvSecurityPolicy.redactValue("Search box", "Rajasthan JEN syllabus")
        )
    }

    @Test
    fun validatesToolAllowlistConsentAndConfirmation() {
        val shell = RvSecurityPolicy.validateToolCall("run_shell", mapOf("cmd" to "ls"), true, true)
        assertFalse(shell.valid)

        val readDenied = RvSecurityPolicy.validateToolCall("read_screen", emptyMap(), screenReadAllowed = false, accessibilityAllowed = true)
        assertFalse(readDenied.valid)
        assertEquals("screen_read", readDenied.requiresPermission)

        val tapDenied = RvSecurityPolicy.validateToolCall("click_element", mapOf("label" to "Search"), true, accessibilityAllowed = false)
        assertFalse(tapDenied.valid)
        assertEquals("accessibility", tapDenied.requiresPermission)

        val sensitiveType = RvSecurityPolicy.validateToolCall("enter_text", mapOf("field_label" to "Password", "text" to "secret"), true, true)
        assertFalse(sensitiveType.valid)

        val msg = RvSecurityPolicy.validateToolCall("prepare_message", mapOf("recipient" to "Ravi", "message" to "Hello"), true, true)
        assertTrue(msg.valid)
        assertTrue(msg.requiresConfirmation)

        val fg = RvSecurityPolicy.validateToolCall("get_foreground_app", emptyMap(), false, false)
        assertTrue(fg.valid)

        val lockDenied = RvSecurityPolicy.validateToolCall("lock_screen", emptyMap(), false, accessibilityAllowed = false)
        assertFalse(lockDenied.valid)
        assertEquals("accessibility", lockDenied.requiresPermission)

        val lockAllowed = RvSecurityPolicy.validateToolCall("lock_screen", emptyMap(), false, accessibilityAllowed = true)
        assertTrue(lockAllowed.valid)

        val dataPanel = RvSecurityPolicy.validateToolCall("open_system_panel", mapOf("panel" to "mobile_data"), false, false)
        assertTrue(dataPanel.valid)

        val badPanel = RvSecurityPolicy.validateToolCall("open_system_panel", mapOf("panel" to "root_shell"), true, true)
        assertFalse(badPanel.valid)

        val qsDenied = RvSecurityPolicy.validateToolCall("open_system_panel", mapOf("panel" to "quick_settings"), false, accessibilityAllowed = false)
        assertFalse(qsDenied.valid)
        assertEquals("accessibility", qsDenied.requiresPermission)
    }

    @Test
    fun matchesWakeWordInEnglishAndDevanagari() {
        val en = RvSecurityPolicy.matchWakeWord("Hello RV YouTube kholo", "Hello RV", 0.7f)
        assertTrue(en.matched)
        assertEquals("youtube kholo", en.remainder)

        val hi = RvSecurityPolicy.matchWakeWord("हेलो आरवी क्रोम खोलो", "Hello RV", 0.7f)
        assertTrue(hi.matched)
        assertEquals("क्रोम खोलो", hi.remainder)

        val shortRv = RvSecurityPolicy.matchWakeWord("RV YouTube kholo", "Hello RV", 0.7f)
        assertTrue(shortRv.matched)
        assertEquals("youtube kholo", shortRv.remainder)

        val noFalse = RvSecurityPolicy.matchWakeWord("service is running fine", "Hello RV", 0.7f)
        assertFalse(noFalse.matched)

        val miss = RvSecurityPolicy.matchWakeWord("What time is it", "Hello RV", 0.5f)
        assertFalse(miss.matched)
    }

    @Test
    fun buildsEncodedExternalUrls() {
        assertNotNull(RvSecurityPolicy.buildGoogleSearchUrl("Rajasthan JEN syllabus"))
        assertTrue(RvSecurityPolicy.buildGoogleSearchUrl("Rajasthan JEN").startsWith("https://www.google.com/search?q="))
        assertTrue(RvSecurityPolicy.buildYouTubeSearchUrl("SSC JE").startsWith("https://www.youtube.com/results?search_query="))
        assertTrue(RvSecurityPolicy.buildWhatsAppDraftUrl("Meeting 5 baje").startsWith("https://wa.me/?text="))
    }

    @Test
    fun routesCommonCommandsOfflineWithoutApiKey() {
        assertEquals("open_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("YouTube kholo")?.toolCall?.name)
        assertEquals("youtube_search", com.rvassistant.android.automation.RvLocalCommandRouter.match("YouTube pe Arijit Singh search karo")?.toolCall?.name)
        assertEquals("web_search", com.rvassistant.android.automation.RvLocalCommandRouter.match("Google pe Rajasthan JEN search karo")?.toolCall?.name)
        assertEquals("lock_screen", com.rvassistant.android.automation.RvLocalCommandRouter.match("phone lock karo")?.toolCall?.name)
        assertEquals("open_system_panel", com.rvassistant.android.automation.RvLocalCommandRouter.match("mobile data on")?.toolCall?.name)
        assertEquals("open_system_panel", com.rvassistant.android.automation.RvLocalCommandRouter.match("wifi off")?.toolCall?.name)
        assertEquals("scroll_screen", com.rvassistant.android.automation.RvLocalCommandRouter.match("go back")?.toolCall?.name)
        assertNull(com.rvassistant.android.automation.RvLocalCommandRouter.match("explain black holes in simple Hindi"))
    }
}

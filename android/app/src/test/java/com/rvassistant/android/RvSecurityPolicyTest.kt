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

        assertTrue(RvSecurityPolicy.validateToolCall("toggle_flashlight", mapOf("state" to "on"), false, false).valid)
        assertFalse(RvSecurityPolicy.validateToolCall("toggle_flashlight", mapOf("state" to "strobe"), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("set_alarm", mapOf("hour" to 6, "minute" to 30), false, false).valid)
        assertFalse(RvSecurityPolicy.validateToolCall("set_alarm", mapOf("hour" to 25, "minute" to 0), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("set_timer", mapOf("seconds" to 300), false, false).valid)
        assertFalse(RvSecurityPolicy.validateToolCall("set_timer", mapOf("seconds" to 0), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("adjust_volume", mapOf("action" to "up"), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("get_battery_status", emptyMap(), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("get_datetime", emptyMap(), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("media_control", mapOf("action" to "pause"), false, false).valid)
        assertTrue(RvSecurityPolicy.validateToolCall("open_settings", mapOf("page" to "wifi"), false, false).valid)
        assertFalse(RvSecurityPolicy.validateToolCall("open_settings", mapOf("page" to "root"), false, false).valid)

        val callDraft = RvSecurityPolicy.validateToolCall("prepare_call", mapOf("recipient" to "Mom"), false, false)
        assertTrue(callDraft.valid)
        assertTrue(callDraft.requiresConfirmation)
        assertFalse(RvSecurityPolicy.validateToolCall("prepare_call", emptyMap(), false, false).valid)
    }

    @Test
    fun matchesViniWakeWordStrictly() {
        val exact = RvSecurityPolicy.matchWakeWord("Vini YouTube kholo", "Vini", 0.7f)
        assertTrue(exact.matched)
        assertEquals("youtube kholo", exact.remainder)

        val spelling = RvSecurityPolicy.matchWakeWord("Vinny battery kitni hai", "Vini", 0.7f)
        assertTrue(spelling.matched)
        assertEquals("battery kitni hai", spelling.remainder)

        val hi = RvSecurityPolicy.matchWakeWord("विनी टॉर्च ऑन करो", "Vini", 0.7f)
        assertTrue(hi.matched)
        assertEquals("टॉर्च ऑन करो", hi.remainder)

        val phonetic = RvSecurityPolicy.matchWakeWord("we knee", "Vini", 0.75f)
        assertTrue(phonetic.matched)

        // Strictness checks: legacy phrases & unrelated sentences must NOT trigger
        assertFalse(RvSecurityPolicy.matchWakeWord("Rv YouTube kholo", "Vini", 0.7f).matched)
        assertFalse(RvSecurityPolicy.matchWakeWord("Only Rv YouTube kholo", "Vini", 0.7f).matched)
        assertFalse(RvSecurityPolicy.matchWakeWord("Hello RV YouTube kholo", "Vini", 0.7f).matched)
        assertFalse(RvSecurityPolicy.matchWakeWord("service is running fine", "Vini", 0.7f).matched)
        assertFalse(RvSecurityPolicy.matchWakeWord("only you can do it", "Vini", 0.7f).matched)
        assertFalse(RvSecurityPolicy.matchWakeWord("What time is it", "Vini", 0.5f).matched)

        // Custom wake word must match strictly and stop matching default "Vini"
        val customHit = RvSecurityPolicy.matchWakeWord("Jarvis YouTube kholo", "Jarvis", 0.7f)
        assertTrue(customHit.matched)
        assertEquals("youtube kholo", customHit.remainder)
        assertFalse(RvSecurityPolicy.matchWakeWord("Vini YouTube kholo", "Jarvis", 0.7f).matched)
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
        assertEquals("toggle_flashlight", com.rvassistant.android.automation.RvLocalCommandRouter.match("flashlight on")?.toolCall?.name)
        assertEquals("off", com.rvassistant.android.automation.RvLocalCommandRouter.match("torch band karo")?.toolCall?.args?.get("state"))
        assertEquals("set_alarm", com.rvassistant.android.automation.RvLocalCommandRouter.match("subah 6:30 am ka alarm lagao")?.toolCall?.name)
        assertEquals(300, com.rvassistant.android.automation.RvLocalCommandRouter.match("5 minute ka timer lagao")?.toolCall?.args?.get("seconds"))
        assertEquals("up", com.rvassistant.android.automation.RvLocalCommandRouter.match("volume badhao")?.toolCall?.args?.get("action"))
        assertEquals("get_battery_status", com.rvassistant.android.automation.RvLocalCommandRouter.match("battery kitni hai")?.toolCall?.name)
        assertEquals("get_datetime", com.rvassistant.android.automation.RvLocalCommandRouter.match("abhi kitne baje hain")?.toolCall?.name)
        assertEquals("pause", com.rvassistant.android.automation.RvLocalCommandRouter.match("gaana roko")?.toolCall?.args?.get("action"))
        val displaySettings = com.rvassistant.android.automation.RvLocalCommandRouter.match("display settings kholo")
        assertEquals("open_settings", displaySettings?.toolCall?.name)
        assertEquals("display", displaySettings?.toolCall?.args?.get("page"))
        assertEquals("prepare_call", com.rvassistant.android.automation.RvLocalCommandRouter.match("Rahul ko call karo")?.toolCall?.name)
        assertEquals("prepare_message", com.rvassistant.android.automation.RvLocalCommandRouter.match("Rahul ko message karo hello")?.toolCall?.name)
        assertEquals("open_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("WhatsApp")?.toolCall?.name)
        assertEquals("open_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("what's up kholo")?.toolCall?.name)
        assertEquals("open_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("you tube chalao")?.toolCall?.name)
        assertEquals("toggle_flashlight", com.rvassistant.android.automation.RvLocalCommandRouter.match("Ok Vini please torch on")?.toolCall?.name)
        assertEquals(300, com.rvassistant.android.automation.RvLocalCommandRouter.match("five minute timer")?.toolCall?.args?.get("seconds"))
        assertEquals(1800, com.rvassistant.android.automation.RvLocalCommandRouter.match("aadha ghanta timer lagao")?.toolCall?.args?.get("seconds"))
        assertEquals("set_alarm", com.rvassistant.android.automation.RvLocalCommandRouter.match("subah chhe baje alarm lagao")?.toolCall?.name)
        assertEquals("open_settings", com.rvassistant.android.automation.RvLocalCommandRouter.match("hotspot settings")?.toolCall?.name)
        assertEquals("open_settings", com.rvassistant.android.automation.RvLocalCommandRouter.match("airplane mode")?.toolCall?.name)
        assertEquals("unlock_phone", com.rvassistant.android.automation.RvLocalCommandRouter.match("phone unlock karo")?.localAction)
        assertTrue(com.rvassistant.android.automation.RvLocalCommandRouter.match("25 plus 15")?.reply?.contains("40") == true)
        assertTrue(com.rvassistant.android.automation.RvLocalCommandRouter.match("50 ka 10 percent")?.reply?.contains("5") == true)
        assertEquals("open_installed_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("Flipkart kholo")?.toolCall?.name)
        assertEquals("open_installed_app", com.rvassistant.android.automation.RvLocalCommandRouter.match("open PhonePe")?.toolCall?.name)
        assertTrue(RvSecurityPolicy.validateToolCall("open_installed_app", mapOf("app" to "Flipkart"), false, false).valid)
        assertFalse(RvSecurityPolicy.validateToolCall("open_installed_app", mapOf("app" to "rm -rf /"), false, false).valid)
        assertEquals("click_element", com.rvassistant.android.automation.RvLocalCommandRouter.match("tap Send")?.toolCall?.name)
        assertEquals("enter_text", com.rvassistant.android.automation.RvLocalCommandRouter.match("type hello bhai")?.toolCall?.name)
        assertEquals("screenshot", com.rvassistant.android.automation.RvLocalCommandRouter.match("screenshot lo")?.toolCall?.args?.get("panel"))
        assertEquals("recents", com.rvassistant.android.automation.RvLocalCommandRouter.match("recent apps")?.toolCall?.args?.get("panel"))
        assertEquals("power_menu", com.rvassistant.android.automation.RvLocalCommandRouter.match("power menu")?.toolCall?.args?.get("panel"))
        assertEquals("vibrate", com.rvassistant.android.automation.RvLocalCommandRouter.match("vibrate mode")?.toolCall?.args?.get("action"))
        assertEquals("sms", com.rvassistant.android.automation.RvLocalCommandRouter.match("Rahul ko sms bhejo hello")?.toolCall?.args?.get("platform"))
        assertEquals("location", com.rvassistant.android.automation.RvLocalCommandRouter.match("location settings")?.toolCall?.args?.get("page"))
        assertTrue(com.rvassistant.android.automation.RvLocalCommandRouter.isLikelyOnlineQuestion("explain black holes in simple Hindi"))
        assertFalse(com.rvassistant.android.automation.RvLocalCommandRouter.isLikelyOnlineQuestion("abcd xyz"))
        assertNotNull(com.rvassistant.android.automation.RvLocalCommandRouter.match("hello"))
        assertNull(com.rvassistant.android.automation.RvLocalCommandRouter.match("explain black holes in simple Hindi"))
    }
}

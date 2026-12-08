package com.regentslabs.mobile

import androidx.compose.ui.graphics.Color
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegentsThemeAndChapterTest {

    @Test
    fun `maps tabs to exact founder-approved chapter accents`() {
        assertEquals(RegentChapter.LILAC, RegentChapter.forTabIndex(0)) // Chat
        assertEquals(RegentChapter.LIME, RegentChapter.forTabIndex(1))  // Wallet
        assertEquals(RegentChapter.CORAL, RegentChapter.forTabIndex(2)) // Agents
        assertEquals(RegentChapter.LILAC, RegentChapter.forTabIndex(3)) // Requests

        assertEquals(8, RegentChapter.LILAC.fieldRamp.size)
        assertEquals(8, RegentChapter.LIME.fieldRamp.size)
        assertEquals(8, RegentChapter.CORAL.fieldRamp.size)
        assertEquals(0.70f, RegentChapter.LILAC.keyMuted.alpha, 0.01f)
        assertEquals(0.70f, RegentChapter.LIME.keyMuted.alpha, 0.01f)
        assertEquals(0.70f, RegentChapter.CORAL.keyMuted.alpha, 0.01f)
        assertEquals(1.05f, RegentFonts.ARCHIVO_CAP_SCALE, 0.0001f)
        assertEquals(Color(0xFF1C1C1C), RegentColors.Bg)
    }

    @Test
    fun `universal privacy mode flags enforce security posture`() {
        assertFalse(RegentUniversalPrivacyMode.STANDARD.requiresSecureWindow)
        assertTrue(RegentUniversalPrivacyMode.DISCREET.hidesBalances)
        assertTrue(RegentUniversalPrivacyMode.DISCREET.requiresSecureWindow)
        assertFalse(RegentUniversalPrivacyMode.DISCREET.forcesPrivacyShield)

        assertTrue(RegentUniversalPrivacyMode.STRICT.hidesBalances)
        assertTrue(RegentUniversalPrivacyMode.STRICT.requiresSecureWindow)
        assertTrue(RegentUniversalPrivacyMode.STRICT.forcesPrivacyShield)
        assertTrue(RegentUniversalPrivacyMode.STRICT.prefersLocalOnly)
    }
}

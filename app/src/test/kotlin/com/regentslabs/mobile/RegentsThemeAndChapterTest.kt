package com.regentslabs.mobile

import androidx.compose.ui.graphics.Color
import com.regentslabs.mobile.core.model.RegentUniversalPrivacyMode
import com.regentslabs.mobile.ui.theme.RegentAppearance
import com.regentslabs.mobile.ui.theme.RegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.YukonTileTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegentsThemeAndChapterTest {

    @Test
    fun `maps tabs to exact Regents Yukon Design System tokens`() {
        assertEquals(RegentChapter.LILAC, RegentChapter.forTabIndex(0)) // Chat
        assertEquals(RegentChapter.LIME, RegentChapter.forTabIndex(1))  // Wallet
        assertEquals(RegentChapter.CORAL, RegentChapter.forTabIndex(2)) // Agents
        assertEquals(RegentChapter.LILAC, RegentChapter.forTabIndex(3)) // Requests

        // Yukon Stone Paper Light default & Obsidian Dark tokens
        assertEquals(Color(0xFFF3F0ED), RegentColors.YukonPaper.bg)
        assertEquals(Color(0xFFFFFFFF), RegentColors.YukonPaper.surface)
        assertEquals(Color(0xFF111113), RegentColors.YukonPaper.chrome)
        assertEquals(Color(0xFFF27D52), RegentColors.YukonPaper.frontierSpark)
        assertEquals(Color(0xFF121214), RegentColors.Obsidian.bg)
        assertEquals(Color(0xFF1A1A1F), RegentColors.Obsidian.surface)

        // Mineral chapters & 12 Yukon mineral tiles
        assertEquals(Color(0xFF19527A), RegentChapter.LILAC.lightKey)
        assertEquals(Color(0xFF1F5B3C), RegentChapter.LIME.lightKey)
        assertEquals(Color(0xFF8B3E2F), RegentChapter.CORAL.lightKey)
        assertEquals(12, YukonTileTone.entries.size)
        assertEquals(Color(0xFF276243), YukonTileTone.FOREST_PINE.top)
        assertEquals(Color(0xFF0A5F55), YukonTileTone.ABYSSAL_TEAL.top)
        assertEquals(Color(0xFF231571), YukonTileTone.ROYAL_INDIGO.top)
        assertEquals(3, RegentAppearance.entries.size)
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

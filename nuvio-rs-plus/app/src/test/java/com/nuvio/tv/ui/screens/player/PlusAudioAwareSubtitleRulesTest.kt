package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlusAudioAwareSubtitleRulesTest {
    @Test
    fun foreignAudioUsesFullPreferredSubtitles() {
        val decision = PlusAudioAwareSubtitleRules.resolve(
            useForcedSubtitles = true,
            preferredTargets = listOf("cs"),
            selectedAudioMatchesPrimaryTarget = false,
            fallbackForcedTarget = null,
        )
        assertFalse(decision.forcedOnly)
        assertEquals(listOf("cs"), decision.targets)
    }

    @Test
    fun matchingAudioUsesForcedOnly() {
        val decision = PlusAudioAwareSubtitleRules.resolve(
            useForcedSubtitles = true,
            preferredTargets = listOf("cs"),
            selectedAudioMatchesPrimaryTarget = true,
            fallbackForcedTarget = null,
        )
        assertTrue(decision.forcedOnly)
        assertEquals("cs", decision.forcedTarget)
        assertEquals(listOf("cs"), decision.targets)
    }

    @Test
    fun subtitlesOffCanStillKeepForcedForPreferredAudio() {
        val decision = PlusAudioAwareSubtitleRules.resolve(
            useForcedSubtitles = true,
            preferredTargets = emptyList(),
            selectedAudioMatchesPrimaryTarget = false,
            fallbackForcedTarget = "cs",
        )
        assertTrue(decision.forcedOnly)
        assertEquals(listOf("cs"), decision.targets)
    }

    @Test
    fun matchingAudioWithoutForcedSubtitlesSuppressesFullSubtitles() {
        val decision = PlusAudioAwareSubtitleRules.resolve(
            useForcedSubtitles = false,
            preferredTargets = listOf("cs"),
            selectedAudioMatchesPrimaryTarget = true,
            fallbackForcedTarget = "cs",
        )
        assertFalse(decision.forcedOnly)
        assertTrue(decision.suppressFullSubtitles)
        assertTrue(decision.targets.isEmpty())
    }

    @Test
    fun foreignAudioStillUsesFullSubtitlesWhenForcedDisabled() {
        val decision = PlusAudioAwareSubtitleRules.resolve(false, listOf("cs", "en"), false, null)
        assertFalse(decision.suppressFullSubtitles)
        assertEquals(listOf("cs", "en"), decision.targets)
    }

    @Test
    fun switchingActualAudioChangesPolicyInBothDirections() {
        for (forced in listOf(false, true)) {
            val foreign = PlusAudioAwareSubtitleRules.resolve(forced, listOf("cs"), false, null)
            val native = PlusAudioAwareSubtitleRules.resolve(forced, listOf("cs"), true, null)
            assertFalse(foreign == native)
            assertTrue(native.suppressFullSubtitles)
            assertEquals(forced, native.forcedOnly)
            assertEquals(if (forced) listOf("cs") else emptyList<String>(), native.targets)
            assertEquals(foreign, PlusAudioAwareSubtitleRules.resolve(forced, listOf("cs"), false, null))
        }
    }

    @Test
    fun noneRemainsNoneWhenForcedDisabled() {
        val decision = PlusAudioAwareSubtitleRules.resolve(false, emptyList(), false, "cs")
        assertTrue(decision.targets.isEmpty())
        assertFalse(decision.forcedOnly)
    }
}

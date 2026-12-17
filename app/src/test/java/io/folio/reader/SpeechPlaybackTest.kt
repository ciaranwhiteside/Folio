package io.folio.reader

import org.junit.Assert.*
import org.junit.Test

class SpeechPlaybackTest {
    @Test fun shareTitleIncludesLocationWithoutRepeatingChapterName() {
        assertEquals("Libahunt.", documentShareTitle("Libahunt", "Libahunt."))
        assertEquals("Study · Page 2 of 4", documentShareTitle("Study", "Page 2 of 4"))
    }

    @Test fun sharePreviewProtectsTheLastCharacter() {
        val exact = "a".repeat(50_000)
        assertEquals(SharedExcerpt(exact, false), sharedExcerpt(exact))
        assertEquals(SharedExcerpt(exact + "…", true), sharedExcerpt(exact + "b"))
        val prefix = exact.dropLast(1)
        assertEquals(SharedExcerpt(prefix + "…", true), sharedExcerpt(prefix + "🌊"))
        assertThrows(IllegalArgumentException::class.java) { sharedExcerpt("   ") }
    }

    @Test fun pauseRateAndVoiceChangesResumeAtTheCurrentWord() {
        val speech = SpeechPlayback()
        val text = "At dawn the tide rose."
        val (first, all) = speech.begin(text)
        assertEquals(text, all)
        assertEquals(3..6, speech.word(first, 3, 7))
        speech.stop()
        assertFalse(speech.complete(first))
        val (second, resumed) = speech.begin(text)
        assertEquals("dawn the tide rose.", resumed)
        assertNull(speech.word(first, 12, 16))
        assertEquals(12..15, speech.word(second, 9, 13))
        assertNull(speech.word(second, 0, 4))
        speech.stop()
        val (third, later) = speech.begin(text)
        assertEquals("tide rose.", later)
        assertFalse(speech.complete(second))
        assertTrue(speech.complete(third))
        assertFalse(speech.complete(third))
        assertEquals(text, speech.begin(text).second)
    }

    @Test fun badEngineOffsetsAndSeekingDoNotSplitSurrogates() {
        val speech = SpeechPlayback()
        val text = "A 🌊 rises"
        val id = speech.begin(text).first
        assertNull(speech.word(id, -1, 1))
        assertNull(speech.word(id, 3, 4))
        assertNull(speech.word(id, 2, 3))
        assertNull(speech.word(id, 4, Int.MAX_VALUE))
        assertEquals(2..3, speech.word(id, 2, 4))
        assertTrue(speech.complete(id, reset = false))
        assertEquals("🌊 rises", speech.begin(text).second)
        speech.stop(reset = true)
        assertEquals(text, speech.begin(text).second)
    }

    @Test fun longSpeechUsesShortNaturalPassagesWithoutLosingText() {
        val prose = "Low tide. High tide.\n\n" + "mountains and oceans ".repeat(300)
        val parts = speechPassages(prose)
        assertEquals(listOf("Low tide.", "High tide."), parts.take(2))
        assertEquals(prose.trim().replace(Regex("\\s+"), " "), parts.joinToString(" "))
        assertTrue(parts.all { it.length in 1..280 })
        val long = "x" + "🌊".repeat(9000)
        val pieces = speechPassages(long)
        assertEquals(long, pieces.joinToString(""))
        assertTrue(pieces.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
        assertTrue(speechPassages("  \n\n").isEmpty())
    }
}

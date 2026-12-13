package com.fayrooz.motarjem.core.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFileCodecTest {
    @Test
    fun srtKeepsCueNumbersTimestampsAndOrder() {
        val source = "1\n00:00:01,000 --> 00:00:02,000\nHello\n\n2\n00:00:03,000 --> 00:00:04,000\nGoodbye\n"
        val parsed = SubtitleFileCodec.parse(source)
        assertEquals(2, parsed.cues.size)
        val output = SubtitleFileCodec.rebuild(parsed, listOf("مرحبا", "مع السلامة"))
        assertTrue(output.contains("1\n00:00:01,000 --> 00:00:02,000\nمرحبا"))
        assertTrue(output.contains("2\n00:00:03,000 --> 00:00:04,000\nمع السلامة"))
        assertTrue(output.endsWith("\n"))
    }

    @Test
    fun vttHeaderAndCueIdentifierArePreserved() {
        val source = "WEBVTT\n\nintro\n00:00:00.000 --> 00:00:01.000\nHello\n"
        val parsed = SubtitleFileCodec.parse(source)
        assertEquals(1, parsed.cues.size)
        val output = SubtitleFileCodec.rebuild(parsed, listOf("أهلاً"))
        assertTrue(output.startsWith("WEBVTT\n\nintro\n00:00:00.000 --> 00:00:01.000"))
        assertTrue(output.endsWith("أهلاً\n"))
    }

    @Test
    fun repeatedWordsAreNotChangedByCodec() {
        val source = "1\n00:00:00,000 --> 00:00:01,000\nلا، لا، لا\n"
        val parsed = SubtitleFileCodec.parse(source)
        assertEquals("لا، لا، لا", parsed.cues.single().text)
    }
}

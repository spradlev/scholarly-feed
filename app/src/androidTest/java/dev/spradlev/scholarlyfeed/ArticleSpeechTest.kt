// SPDX-License-Identifier: AGPL-3.0-or-later

package dev.spradlev.scholarlyfeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSpeechTest {
    @Test
    fun speechChunksStayWithinLimitAndKeepParagraphIndexes() {
        val chunkLimit = 10
        val chunks = articleSpeechChunks(
            title = "A short title",
            paragraphs = listOf("one two three four", "last paragraph"),
            maxChunkLength = chunkLimit,
        )

        assertTrue(chunks.all { it.text.length <= chunkLimit })
        assertNull(chunks.first().paragraphIndex)
        assertEquals(
            "one two three four",
            chunks.filter { it.paragraphIndex == 0 }.joinToString(" ") { it.text },
        )
        assertEquals(
            "last paragraph",
            chunks.filter { it.paragraphIndex == 1 }.joinToString(" ") { it.text },
        )
    }

    @Test
    fun speechUtterancePositionRejectsMalformedIds() {
        assertEquals(
            SpeechUtterancePosition("session", 2, 14),
            parseSpeechUtterancePosition("session|2|14"),
        )
        assertNull(parseSpeechUtterancePosition(null))
        assertNull(parseSpeechUtterancePosition("session|two|14"))
    }
}

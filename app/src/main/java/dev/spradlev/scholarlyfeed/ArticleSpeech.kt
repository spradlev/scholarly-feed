// SPDX-License-Identifier: AGPL-3.0-or-later

package dev.spradlev.scholarlyfeed

internal data class ArticleSpeechChunk(
    val text: String,
    val paragraphIndex: Int?,
)

internal data class SpeechUtterancePosition(
    val sessionId: String,
    val chunkIndex: Int,
    val baseOffset: Int,
)

internal data class ArticleSpeechPlayerUiState(
    val canPlay: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
)

internal data class ArticleSpeechPlayerActions(
    val toggle: () -> Unit = {},
    val stop: () -> Unit = {},
)

internal fun articleSpeechChunks(
    title: String,
    paragraphs: List<String>,
    maxChunkLength: Int = 3_500,
): List<ArticleSpeechChunk> {
    require(maxChunkLength >= 2)

    return buildList {
        addSpeechChunks(title, null, maxChunkLength)
        paragraphs.forEachIndexed { index, paragraph ->
            addSpeechChunks(paragraph, index, maxChunkLength)
        }
    }
}

internal fun parseSpeechUtterancePosition(value: String?): SpeechUtterancePosition? {
    val parts = value?.split('|') ?: return null
    if (parts.size != 3) return null

    return SpeechUtterancePosition(
        sessionId = parts[0],
        chunkIndex = parts[1].toIntOrNull() ?: return null,
        baseOffset = parts[2].toIntOrNull() ?: return null,
    )
}

private fun MutableList<ArticleSpeechChunk>.addSpeechChunks(
    text: String,
    paragraphIndex: Int?,
    maxChunkLength: Int,
) {
    var current = StringBuilder()

    fun flush() {
        if (current.isNotEmpty()) {
            add(ArticleSpeechChunk(current.toString(), paragraphIndex))
            current = StringBuilder()
        }
    }

    text.trim()
        .split(SENTENCE_BOUNDARY)
        .filter(String::isNotEmpty)
        .forEach { sentence ->
            val words = sentence.split(Regex("\\s+")).filter(String::isNotEmpty)
            words.forEach { word ->
                if (word.length > maxChunkLength) {
                    flush()
                    var start = 0
                    while (start < word.length) {
                        var end = minOf(start + maxChunkLength, word.length)
                        if (
                            end < word.length &&
                            Character.isHighSurrogate(word[end - 1]) &&
                            Character.isLowSurrogate(word[end])
                        ) {
                            end--
                        }
                        add(ArticleSpeechChunk(word.substring(start, end), paragraphIndex))
                        start = end
                    }
                } else {
                    val additionalLength = word.length + if (current.isEmpty()) 0 else 1
                    if (current.length + additionalLength > maxChunkLength) flush()
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(word)
                }
            }
            flush()
        }
}

private val SENTENCE_BOUNDARY = Regex("(?<=[.!?])\\s+")

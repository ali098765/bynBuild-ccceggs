package com.fayrooz.motarjem.core.translation

/** Keeps cue identifiers, timestamps, order and non-cue blocks untouched. */
object SubtitleFileCodec {
    data class CueBlock(val prefix: List<String>, val text: String)

    data class ParsedFile(
        val blocks: List<String>,
        val cues: List<CueBlock>,
        val separator: String,
        val hadFinalNewline: Boolean
    )

    fun parse(content: String): ParsedFile {
        val normalized = content.replace("\r\n", "\n").replace('\r', '\n')
        val finalNewline = normalized.endsWith('\n')
        val blocks = normalized.trimEnd('\n').split(Regex("\\n[ \\t]*\\n+"))
        val cues = blocks.mapNotNull { block ->
            val lines = block.split('\n')
            val timeIndex = lines.indexOfFirst { it.contains("-->") }
            if (timeIndex < 0 || timeIndex >= lines.lastIndex) null
            else CueBlock(lines.take(timeIndex + 1), lines.drop(timeIndex + 1).joinToString("\n"))
        }
        return ParsedFile(blocks, cues, "\n\n", finalNewline)
    }

    fun rebuild(parsed: ParsedFile, translatedCues: List<String>): String {
        require(translatedCues.size == parsed.cues.size)
        var cueIndex = 0
        val rebuilt = parsed.blocks.map { block ->
            val lines = block.split('\n')
            val timeIndex = lines.indexOfFirst { it.contains("-->") }
            if (timeIndex < 0 || timeIndex >= lines.lastIndex) block
            else {
                val prefix = lines.take(timeIndex + 1)
                prefix.joinToString("\n") + "\n" + translatedCues[cueIndex++]
            }
        }.joinToString(parsed.separator)
        return if (parsed.hadFinalNewline) "$rebuilt\n" else rebuilt
    }
}

package com.fayrooz.motarjem.core.translation

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.InputStream
import java.util.zip.ZipInputStream

object DocxTextExtractor {
    fun extract(input: InputStream): String {
        var documentXml: String? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    documentXml = zip.readBytes().toString(Charsets.UTF_8)
                    break
                }
            }
        }
        val xml = documentXml ?: error("ملف DOCX غير صالح أو لا يحتوي مستند Word.")
        val document = Jsoup.parse(xml, "", Parser.xmlParser())
        val paragraphs = document.getElementsByTag("w:p").map { paragraph ->
            paragraph.getElementsByTag("w:t").joinToString("") { it.text() }.trim()
        }.filter { it.isNotBlank() }
        return paragraphs.joinToString("\n").also { require(it.isNotBlank()) { "ملف Word لا يحتوي نصاً قابلاً للاستخراج." } }
    }
}

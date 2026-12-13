package com.fayrooz.motarjem.core.translation

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ImageTranslationResult(val extractedText: String, val translatedText: String)

class TextTranslationEngine {
    private val client = OkHttpClient.Builder()
        .callTimeout(75, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun translate(text: String, apiKey: String, dialect: String): String =
        translateSegments(listOf(text), apiKey, dialect).single()

    suspend fun translateSegments(segments: List<String>, apiKey: String, dialect: String): List<String> {
        require(apiKey.isNotBlank()) { "أدخل مفتاح OpenAI API من الإعدادات." }
        require(dialect.isNotBlank()) { "اختار اللهجة أولاً." }
        if (segments.isEmpty()) return emptyList()
        val results = ArrayList<String>(segments.size)
        var context = ""
        for (batch in segments.chunked(15)) {
            val translated = translateBatch(batch, apiKey, dialect, context)
            results.addAll(translated)
            context = batch.zip(translated)
                .takeLast(20)
                .joinToString("\n") { (source, target) -> "SOURCE: $source\nTRANSLATION: $target" }
                .takeLast(3500)
        }
        return results
    }

    private suspend fun translateBatch(
        segments: List<String>,
        apiKey: String,
        dialect: String,
        previousContext: String
    ): List<String> = withContext(Dispatchers.IO) {
        val targetDialect = targetDialectPrompt(dialect)
        val contextInstruction = if (previousContext.isBlank()) "" else
            "Use this recent subtitle context only to keep names, relationships, and terminology consistent. Do not repeat or translate this context again:\n$previousContext"
        val systemPrompt = """
            You are a professional subtitle and text translator. Detect the source language automatically.
            Translate faithfully into $targetDialect only. Preserve the full meaning, names, numbers,
            jokes, sarcasm, slang, profanity, insults, emotional intensity, and genuine repetitions.
            Never censor, summarize, omit, add explanations, or invent speech. Keep formatting and inline
            subtitle tags such as <i>, <b>, and speaker labels intact. $contextInstruction
            Return only a JSON object with a string array named translations, in the exact same order and count as the input array.
        """.trimIndent()
        val userPayload = JSONObject().put("segments", JSONArray(segments))
        val requestJson = JSONObject()
            .put("model", "gpt-6-luna")
            .put("reasoning_effort", "none")
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userPayload.toString())))
        val request = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(responseText).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "فشل طلب الترجمة (${response.code}).")
            }
            val content = JSONObject(responseText).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
            val translated = JSONObject(content).getJSONArray("translations")
            if (translated.length() != segments.size) {
                throw IllegalStateException("محرك الترجمة أعاد عدداً مختلفاً من المقاطع؛ لم يتم تغيير الملف الأصلي.")
            }
            List(translated.length()) { index -> translated.getString(index) }
        }
    }

    private fun targetDialectPrompt(dialect: String): String = when (dialect) {
        "العربية الفصحى" -> "clear, natural Modern Standard Arabic"
        "اللهجة العراقية" -> "natural everyday Baghdadi Iraqi Arabic, never Egyptian, Gulf, or Modern Standard Arabic"
        "اللهجة الخليجية العامة" -> "natural contemporary Gulf Arabic"
        "اللهجة السعودية النجدية" -> "natural Najdi Saudi Arabic"
        "اللهجة الحجازية" -> "natural Hijazi Arabic"
        "اللهجة الكويتية" -> "natural Kuwaiti Arabic"
        "اللهجة الإماراتية" -> "natural Emirati Arabic"
        "اللهجة القطرية" -> "natural Qatari Arabic"
        "اللهجة البحرينية" -> "natural Bahraini Arabic"
        "اللهجة العمانية" -> "natural Omani Arabic"
        "اللهجة المصرية" -> "natural contemporary Egyptian Arabic"
        "اللهجة الشامية العامة" -> "natural Levantine Arabic"
        "اللهجة اللبنانية" -> "natural Lebanese Arabic"
        "اللهجة السورية" -> "natural Syrian Arabic"
        "اللهجة الفلسطينية" -> "natural Palestinian Arabic"
        "اللهجة الأردنية" -> "natural Jordanian Arabic"
        "اللهجة المغربية" -> "natural Moroccan Darija"
        "اللهجة السودانية" -> "natural Sudanese Arabic"
        "اللهجة اليمنية" -> "natural Yemeni Arabic"
        "اللهجة التونسية" -> "natural Tunisian Arabic"
        "اللهجة الجزائرية" -> "natural Algerian Darija"
        "اللهجة الليبية" -> "natural Libyan Arabic"
        "اللهجة الموريتانية" -> "natural Hassaniya Mauritanian Arabic"
        else -> dialect
    }

    suspend fun translateImage(imageBytes: ByteArray, mimeType: String, apiKey: String, dialect: String): ImageTranslationResult {
        require(apiKey.isNotBlank()) { "أدخل مفتاح OpenAI API من الإعدادات." }
        require(dialect.isNotBlank()) { "اختار اللهجة أولاً." }
        require(imageBytes.isNotEmpty() && imageBytes.size <= 10 * 1024 * 1024) { "حجم الصورة فارغ أو أكبر من 10MB." }
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp", "image/gif")) { "صيغة الصورة غير مدعومة." }
        val targetDialect = targetDialectPrompt(dialect)
        return withContext(Dispatchers.IO) {
            val encoded = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            val userContent = JSONArray()
                .put(JSONObject().put("type", "text").put("text", "Read every legible text item in this image in natural reading order, then translate it into $targetDialect. Preserve names, numbers, punctuation, profanity, and line order. Do not describe the image or add explanations."))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject()
                    .put("url", "data:$mimeType;base64,$encoded")
                    .put("detail", "original")))
            val requestJson = JSONObject()
                .put("model", "gpt-6-luna")
                .put("reasoning_effort", "none")
                .put("response_format", JSONObject().put("type", "json_object"))
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "You are an accurate multilingual OCR and translator. Extract all readable text, preserve its order, then translate faithfully into $targetDialect. Never censor, summarize, omit, or invent. Return only JSON with string fields extracted_text and translated_text."))
                    .put(JSONObject().put("role", "user").put("content", userContent)))
            val request = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(requestJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val responseText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val message = runCatching { JSONObject(responseText).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "فشلت قراءة الصورة (${response.code}).")
                }
                val content = JSONObject(responseText).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                val result = JSONObject(content)
                val extracted = result.optString("extracted_text").trim()
                val translated = result.optString("translated_text").trim()
                require(extracted.isNotBlank() && translated.isNotBlank()) { "لم يتم العثور على نص واضح في الصورة." }
                ImageTranslationResult(extracted, translated)
            }
        }
    }

}

package com.fayrooz.motarjem.core.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class VoiceCreationEngine {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    suspend fun createIraqiFemale(apiKey: String): String = create(
        apiKey = apiKey,
        name = "FAYROOZ Iraqi Female",
        prompt = "An original adult feminine voice speaking natural contemporary Baghdadi Iraqi Arabic. Medium-high pitch, warm and clear timbre, smooth connected speech, lively but controlled conversational pace. Use native Iraqi Arabic vowels, consonants, stress and sentence melody. Do not sound Egyptian, Gulf, or like formal Modern Standard Arabic. Avoid exaggerated theatrical delivery.",
        scriptHint = "هلا بيك، شلونك اليوم؟ آني هسه دا أشوف شنو صار بالموضوع، وإذا أكو شي يحتاج توضيح أشرحلك إياه. لا تستعجل، خل نكمل الحچي وحدة وحدة حتى ما نضيّع أي تفصيل. زين، هسه نرجع للنقطة اللي كنا نحچي بيها."
    )

    suspend fun createIraqiMale(apiKey: String): String = create(
        apiKey = apiKey,
        name = "FAYROOZ Iraqi Male",
        prompt = "An original adult masculine voice speaking natural contemporary Baghdadi Iraqi Arabic. Medium-low pitch, warm resonant timbre, clear consonants, natural connected speech and steady conversational pace. Use native Iraqi Arabic vowels, stress and sentence melody. Do not sound Egyptian, Gulf, or like formal Modern Standard Arabic. Avoid exaggerated theatrical delivery.",
        scriptHint = "هلا، شلونك؟ آني دا أتابع الموضوع وياك، وإذا صار أي تغيير راح أوضحه إلك بشكل مباشر. خل نركز على التفاصيل المهمة، وما نختصر أي كلام انحچى فعلاً. تمام، نكمل من المكان اللي وقفنا بيه."
    )

    private suspend fun create(apiKey: String, name: String, prompt: String, scriptHint: String): String =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "أدخل مفتاح OpenAI API أولاً." }
            val body = JSONObject()
                .put("type", "prompt")
                .put("name", name)
                .put("prompt", prompt)
                .put("script_hint", scriptHint)
                .put("model", "auto")
            val request = Request.Builder()
                .url("https://api.openai.com/v1/audio/voices")
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val content = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val message = runCatching { JSONObject(content).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "فشل إنشاء الصوت (${response.code}). تحقق من صلاحيات مفتاح API وإمكانية إنشاء الأصوات.")
                }
                JSONObject(content).getString("id")
            }
        }
}

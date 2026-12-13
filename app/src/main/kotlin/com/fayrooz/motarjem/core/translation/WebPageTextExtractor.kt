package com.fayrooz.motarjem.core.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

class WebPageTextExtractor {
    private val client = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun extract(url: String): String = withContext(Dispatchers.IO) {
        val parsedUrl = url.trim().toHttpUrlOrNull()
            ?: throw IllegalArgumentException("أدخل رابط موقع آمن يبدأ بـ https://")
        require(parsedUrl.scheme == "https") { "لأمان الاتصال، افتح المواقع التي تستخدم HTTPS فقط." }
        val request = Request.Builder()
            .url(parsedUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("فشل فتح الموقع (${response.code}).")
            val html = response.body?.string().orEmpty()
            require(html.isNotBlank()) { "الموقع أرسل صفحة فارغة." }
            val document = Jsoup.parse(html, parsedUrl.toString())
            document.select("script,style,noscript,svg,iframe,nav,footer,header,form,button").remove()
            val text = document.body().text().trim()
            require(text.isNotBlank()) { "ما لكينا نصاً قابلاً للاستخراج؛ قد يكون الموقع يعتمد على JavaScript أو تسجيل الدخول." }
            text.take(30000)
        }
    }
}

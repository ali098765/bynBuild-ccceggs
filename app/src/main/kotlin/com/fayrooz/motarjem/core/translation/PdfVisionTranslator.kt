package com.fayrooz.motarjem.core.translation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class PdfVisionTranslator(private val context: Context, private val engine: TextTranslationEngine) {
    suspend fun translateScannedPdf(uri: Uri, apiKey: String, dialect: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): ImageTranslationResult =
        withContext(Dispatchers.IO) {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("تعذر فتح ملف PDF")
            descriptor.use { fileDescriptor ->
                PdfRenderer(fileDescriptor).use { renderer ->
                    require(renderer.pageCount in 1..30) { "الملف يحتوي أكثر من 30 صفحة ممسوحة؛ قسّمه إلى ملفات أصغر لتجنب كلفة ووقت كبيرين." }
                    val original = StringBuilder()
                    val translated = StringBuilder()
                    for (index in 0 until renderer.pageCount) {
                        val page = renderer.openPage(index)
                        val bitmap = try {
                            val scale = minOf(2.5f, 3000f / maxOf(page.width, page.height))
                            Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            ).also { page.render(it, Rect(0, 0, it.width, it.height), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                        } finally {
                            page.close()
                        }
                        val bytes = try {
                            ByteArrayOutputStream().use { output ->
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)) { "تعذر تجهيز صورة الصفحة ${index + 1}" }
                                output.toByteArray()
                            }
                        } finally {
                            bitmap.recycle()
                        }
                        val result = engine.translateImage(bytes, "image/jpeg", apiKey, dialect)
                        onProgress(index + 1, renderer.pageCount)
                        original.append("[صفحة ${index + 1}]\n").append(result.extractedText).append("\n\n")
                        translated.append("[صفحة ${index + 1}]\n").append(result.translatedText).append("\n\n")
                    }
                    ImageTranslationResult(original.toString().trim(), translated.toString().trim())
                }
            }
        }
}

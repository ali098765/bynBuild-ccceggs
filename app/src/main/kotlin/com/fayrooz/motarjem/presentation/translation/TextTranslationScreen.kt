package com.fayrooz.motarjem.presentation.translation

import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fayrooz.motarjem.core.translation.SubtitleFileCodec
import com.fayrooz.motarjem.core.translation.DocxTextExtractor
import com.fayrooz.motarjem.core.translation.PdfVisionTranslator
import com.fayrooz.motarjem.core.translation.TextTranslationEngine
import com.fayrooz.motarjem.core.translation.WebPageTextExtractor
import com.fayrooz.motarjem.data.repository.UserPreferencesRepository
import com.fayrooz.motarjem.data.repository.ArabicDialectOptions
import com.fayrooz.motarjem.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextTranslationScreen(onBack: () -> Unit, onOpenCamera: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val repository = remember { UserPreferencesRepository(context.applicationContext) }
    val engine = remember { TextTranslationEngine() }
    val webPageExtractor = remember { WebPageTextExtractor() }

    var apiKey by remember { mutableStateOf("") }
    var sourceText by remember { mutableStateOf("") }
    var webpageUrl by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var selectedDialect by remember { mutableStateOf("اختار اللهجة") }
    var dialectMenuExpanded by remember { mutableStateOf(false) }
    var subtitleSource by remember { mutableStateOf<String?>(null) }
    var scannedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var subtitleResult by remember { mutableStateOf<String?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("ترجم نصاً أو موقعاً أو افتح SRT / VTT أو PDF أو صورة") }
    var busy by remember { mutableStateOf(false) }
    var exportContent by remember { mutableStateOf<String?>(null) }
    var exportName by remember { mutableStateOf("translated.txt") }

    LaunchedEffect(Unit) {
        apiKey = repository.apiKeyFlow.first()
        selectedDialect = repository.targetDialectFlow.first().ifBlank { "اختار اللهجة" }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        val content = exportContent
        if (uri != null && content != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(content) }
                            ?: error("تعذر إنشاء الملف")
                    }
                }.onSuccess { status = "تم حفظ الملف المترجم" }
                    .onFailure { status = "فشل حفظ الملف: ${it.message}" }
            }
        }
    }

    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                if (apiKey.isBlank()) { status = "أدخل مفتاح OpenAI API من الإعدادات أولاً"; return@launch }
                if (selectedDialect !in ArabicDialectOptions.values) { status = "اختار اللهجة أولاً"; return@launch }
                busy = true
                scannedPdfUri = null
                subtitleSource = null
                translatedText = ""
                runCatching {
                    val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("تعذر قراءة الصورة")
                    }
                    val result = engine.translateImage(bytes, mimeType, apiKey, selectedDialect)
                    sourceText = result.extractedText
                    scannedPdfUri = null
                    subtitleSource = null
                    subtitleResult = null
                    selectedFileName = "image-ocr"
                    translatedText = result.translatedText
                    exportContent = translatedText
                    exportName = "fayrooz-image-translation.txt"
                    status = "تم استخراج النص وترجمته باستخدام الرؤية متعددة اللغات"
                }.onFailure { status = "تعذرت ترجمة الصورة: ${it.message}" }
                busy = false
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                scannedPdfUri = null
                subtitleSource = null
                runCatching {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else "document.txt"
                    } ?: "document.txt"
                    val extension = name.substringAfterLast('.', "txt").lowercase()
                    require(extension in setOf("pdf", "srt", "vtt", "txt", "md", "docx")) { "صيغة الملف غير مدعومة؛ استخدم PDF أو DOCX أو SRT أو VTT أو TXT أو MD." }
                    val content = withContext(Dispatchers.IO) {
                        if (extension == "pdf") {
                            PDFBoxResourceLoader.init(context.applicationContext)
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                PDDocument.load(stream).use { document -> PDFTextStripper().getText(document) }
                            } ?: error("تعذر قراءة ملف PDF")
                        } else if (extension == "docx") {
                            context.contentResolver.openInputStream(uri)?.use { DocxTextExtractor.extract(it) }
                                ?: error("تعذر قراءة ملف Word")
                        } else {
                            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: error("تعذر قراءة الملف")
                        }
                    }
                    if (extension == "srt" || extension == "vtt") {
                        val parsed = SubtitleFileCodec.parse(content)
                        require(parsed.cues.isNotEmpty()) { "الملف ما يحتوي مقاطع ترجمة قابلة للقراءة." }
                        subtitleSource = content
                        scannedPdfUri = null
                        subtitleResult = null
                        sourceText = content
                        translatedText = ""
                        selectedFileName = name
                        status = "تم فتح $name · ${parsed.cues.size} مقطع"
                    } else {
                        translatedText = ""
                        subtitleSource = null
                        subtitleResult = null
                        selectedFileName = name
                        exportName = name.substringBeforeLast('.', name) + "_ar.txt"
                        if (extension == "pdf" && content.isBlank()) {
                            scannedPdfUri = uri
                            sourceText = "هذا PDF ممسوح ضوئياً؛ اضغط ترجم لاستخراج النص من الصفحات."
                            status = "ملف PDF مصوّر · سيُستخدم GPT-6 Luna لقراءة الصفحات وترجمتها"
                        } else {
                            require(content.isNotBlank()) { "الملف فارغ." }
                            scannedPdfUri = null
                            sourceText = content
                            status = if (extension == "pdf") "تم استخراج النص من $name · راجع النص ثم اضغط ترجم" else if (extension == "docx") "تم استخراج نص Word من $name · التنسيق الأصلي لا يُحفظ" else "تم فتح $name كنص"
                        }
                    }
                }.onFailure { status = "تعذر فتح الملف: ${it.message}" }
                busy = false
            }
        }
    }

    AmbientBackground {
        Scaffold(
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("ترجمة النصوص والملفات", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color.Transparent
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), borderColor = NeonCyan, borderAlpha = 0.25f) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("لهجة الترجمة", color = Color.White, fontWeight = FontWeight.Bold)
                        ExposedDropdownMenuBox(
                            expanded = dialectMenuExpanded,
                            onExpandedChange = { dialectMenuExpanded = !dialectMenuExpanded }
                        ) {
                            OutlinedTextField(
                                value = selectedDialect,
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth().menuAnchor(),
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dialectMenuExpanded) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                    focusedBorderColor = NeonCyan, unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                                )
                            )
                            ExposedDropdownMenu(expanded = dialectMenuExpanded, onDismissRequest = { dialectMenuExpanded = false }) {
                                ArabicDialectOptions.values.forEach { dialect ->
                                    DropdownMenuItem(text = { Text(dialect) }, onClick = {
                                        selectedDialect = dialect
                                        dialectMenuExpanded = false
                                        scope.launch { repository.updateTargetDialect(dialect) }
                                    })
                                }
                            }
                        }
                        OutlinedTextField(
                            value = sourceText,
                            onValueChange = {
                                sourceText = it
                                scannedPdfUri = null
                                if (subtitleSource != null) subtitleSource = it else subtitleSource = null
                                subtitleResult = null
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                            placeholder = { Text("اكتب النص هنا أو افتح ملفاً...", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                focusedBorderColor = NeonCyan, unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                            )
                        )
                        OutlinedButton(onClick = onOpenCamera, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("ترجمة الكاميرا المباشرة")
                        }
                        OutlinedTextField(
                            value = webpageUrl,
                            onValueChange = { webpageUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text("رابط الموقع https://...", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = NeonPurple)
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (apiKey.isBlank()) { status = "أدخل مفتاح OpenAI API من الإعدادات أولاً"; return@launch }
                                    if (selectedDialect !in ArabicDialectOptions.values) { status = "اختار اللهجة أولاً"; return@launch }
                                    if (webpageUrl.isBlank()) { status = "أدخل رابط الموقع أولاً"; return@launch }
                                    busy = true
                                    runCatching {
                                        val extracted = webPageExtractor.extract(webpageUrl)
                                        sourceText = extracted
                                        scannedPdfUri = null
                                        subtitleSource = null
                                        subtitleResult = null
                                        selectedFileName = webpageUrl
                                        status = "تم استخراج نص الموقع؛ جاري ترجمته..."
                                        translatedText = engine.translate(extracted, apiKey, selectedDialect)
                                        exportContent = translatedText
                                        exportName = "fayrooz-webpage-translation.txt"
                                        status = "اكتملت ترجمة نص الموقع"
                                    }.onFailure { status = "تعذرت ترجمة الموقع: ${it.message}" }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("استخراج وترجمة الموقع") }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { openLauncher.launch(arrayOf("text/*", "application/x-subrip", "text/vtt", "application/pdf", "application/octet-stream")) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(4.dp)); Text("ملف", fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = { imageLauncher.launch("image/*") }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Image, contentDescription = null)
                                Spacer(Modifier.width(4.dp)); Text("صورة OCR", fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        if (apiKey.isBlank()) { status = "أدخل مفتاح OpenAI API من الإعدادات أولاً"; return@launch }
                                        if (selectedDialect !in ArabicDialectOptions.values) { status = "اختار اللهجة أولاً"; return@launch }
                                        if (scannedPdfUri == null && subtitleSource == null && sourceText.isBlank()) { status = "اكتب نصاً أو افتح ملفاً أولاً"; return@launch }
                                        busy = true
                                        translatedText = ""
                                        subtitleResult = null
                                        runCatching {
                                            if (scannedPdfUri != null) {
                                                status = "جاري قراءة وترجمة صفحات PDF المصوّر..."
                                                val result = PdfVisionTranslator(context.applicationContext, engine)
                                                    .translateScannedPdf(scannedPdfUri!!, apiKey, selectedDialect) { current, total ->
                                                        scope.launch(Dispatchers.Main) { status = "جاري ترجمة صفحة $current من $total..." }
                                                    }
                                                sourceText = result.extractedText
                                                translatedText = result.translatedText
                                                scannedPdfUri = null
                                                exportContent = translatedText
                                                exportName = selectedFileName.substringBeforeLast('.', "pdf") + "_ar.txt"
                                                status = "اكتملت قراءة وترجمة صفحات PDF"
                                            } else if (subtitleSource != null) {
                                                val parsed = SubtitleFileCodec.parse(subtitleSource!!)
                                                status = "جاري ترجمة ${parsed.cues.size} مقطع..."
                                                val translated = engine.translateSegments(parsed.cues.map { it.text }, apiKey, selectedDialect)
                                                subtitleResult = SubtitleFileCodec.rebuild(parsed, translated)
                                                exportContent = subtitleResult
                                                val extension = selectedFileName.substringAfterLast('.', "srt")
                                                exportName = selectedFileName.substringBeforeLast('.', "subtitles") + "_ar." + extension
                                                status = "اكتملت ترجمة ${parsed.cues.size} مقطع مع الحفاظ على التوقيت"
                                            } else {
                                                translatedText = engine.translate(sourceText, apiKey, selectedDialect)
                                                exportContent = translatedText
                                                exportName = "fayrooz-translation.txt"
                                                status = "اكتملت الترجمة"
                                            }
                                        }.onFailure { status = "فشلت الترجمة: ${it.message}" }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepSpace)
                            ) {
                                Icon(Icons.Default.Translate, contentDescription = null)
                                Spacer(Modifier.width(4.dp)); Text("ترجم", fontSize = 12.sp)
                            }
                        }
                    }
                }

                val result = subtitleResult ?: translatedText
                if (result.isNotEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), borderColor = NeonPurple, borderAlpha = 0.3f) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(if (subtitleResult != null) "ملف الترجمة الناتج" else "النص المترجم", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(result, color = Color.White, lineHeight = 23.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(result)); status = "تم نسخ الترجمة" }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null); Spacer(Modifier.width(5.dp)); Text("نسخ")
                                }
                                Button(onClick = { saveLauncher.launch(exportName) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = NeonPurple)) {
                                    Icon(Icons.Default.SaveAlt, contentDescription = null); Spacer(Modifier.width(5.dp)); Text("تصدير")
                                }
                            }
                        }
                    }
                }

                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NeonCyan)
                Text(status, color = TextSecondary, fontSize = 12.sp)
                if (selectedFileName.isNotBlank()) Text("الملف: $selectedFileName", color = NeonCyan, fontSize = 12.sp)
            }
        }
    }
}

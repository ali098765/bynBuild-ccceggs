package com.fayrooz.motarjem.presentation.translation

import android.Manifest
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.fayrooz.motarjem.core.translation.TextTranslationEngine
import com.fayrooz.motarjem.data.repository.UserPreferencesRepository
import com.fayrooz.motarjem.ui.theme.AmbientBackground
import com.fayrooz.motarjem.ui.theme.DeepSpace
import com.fayrooz.motarjem.ui.theme.GlassCard
import com.fayrooz.motarjem.ui.theme.NeonCyan
import com.fayrooz.motarjem.ui.theme.NeonPurple
import com.fayrooz.motarjem.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalGetImage::class)
@Composable
fun CameraTranslationScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val repository = remember { UserPreferencesRepository(context.applicationContext) }
    val engine = remember { TextTranslationEngine() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val lastSeen = remember { AtomicReference("") }

    var cameraAllowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val cameraProviderRef = remember { AtomicReference<ProcessCameraProvider?>(null) }
    val analysisRef = remember { AtomicReference<ImageAnalysis?>(null) }
    var imageCaptureUseCase by remember { mutableStateOf<ImageCapture?>(null) }
    var apiKey by remember { mutableStateOf("") }
    var dialect by remember { mutableStateOf("") }
    var extractedText by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var lastTranslatedText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("وجّه الكاميرا نحو نص واضح") }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraAllowed = granted
        status = if (granted) "جاري تشغيل الكاميرا..." else "تم رفض إذن الكاميرا"
    }

    LaunchedEffect(Unit) {
        apiKey = repository.apiKeyFlow.first()
        dialect = repository.targetDialectFlow.first()
        if (!cameraAllowed) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(cameraAllowed) {
        if (!cameraAllowed) return@LaunchedEffect
        runCatching {
            val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
            cameraProviderRef.set(provider)
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val mediaImage = proxy.image
                if (mediaImage == null) {
                    proxy.close()
                } else {
                    val input = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                    recognizer.process(input)
                        .addOnSuccessListener(context.mainExecutor) { result ->
                            val text = result.text.trim()
                            if (text.length >= 3 && text != lastSeen.get()) {
                                lastSeen.set(text)
                                extractedText = text
                            }
                        }
                        .addOnFailureListener(context.mainExecutor) { error ->
                            status = "تعذر قراءة النص: ${error.message}"
                        }
                        .addOnCompleteListener(context.mainExecutor) { proxy.close() }
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, imageCapture)
            analysisRef.set(analysis)
            imageCaptureUseCase = imageCapture
            status = "الكاميرا تعمل · وجّهها نحو النص"
        }.onFailure { status = "تعذر تشغيل الكاميرا: ${it.message}" }
    }

    LaunchedEffect(extractedText, dialect, apiKey) {
        if (extractedText.isBlank() || extractedText == lastTranslatedText) return@LaunchedEffect
        if (apiKey.isBlank() || dialect.isBlank()) {
            status = "أدخل مفتاح API واختر اللهجة من الإعدادات"
            return@LaunchedEffect
        }
        delay(1400)
        if (extractedText == lastTranslatedText) return@LaunchedEffect
        busy = true
        status = "جاري ترجمة النص الظاهر..."
        runCatching { engine.translate(extractedText, apiKey, dialect) }
            .onSuccess {
                translatedText = it
                lastTranslatedText = extractedText
                status = "تم تحديث الترجمة"
            }
            .onFailure { status = "تعذرت الترجمة: ${it.message}" }
        busy = false
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisRef.get()?.clearAnalyzer()
            imageCaptureUseCase = null
            cameraProviderRef.get()?.unbindAll()
            recognizer.close()
            executor.shutdown()
            captureExecutor.shutdown()
        }
    }

    fun captureAndTranslate() {
        if (apiKey.isBlank() || dialect.isBlank()) {
            status = "أدخل مفتاح API واختر اللهجة من الإعدادات"
            return
        }
        val capture = imageCaptureUseCase
        if (capture == null) {
            status = "الكاميرا غير جاهزة بعد"
            return
        }
        busy = true
        status = "جاري التقاط المشهد وقراءة النص بكل اللغات..."
        capture.takePicture(captureExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bytes = try { image.toJpegBytes() } catch (_: Exception) { null } finally { image.close() }
                if (bytes == null) {
                    scope.launch(Dispatchers.Main) { busy = false; status = "تعذر تجهيز صورة الكاميرا" }
                    return
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val result = engine.translateImage(bytes, "image/jpeg", apiKey, dialect)
                        withContext(Dispatchers.Main) {
                            extractedText = result.extractedText
                            translatedText = result.translatedText
                            lastTranslatedText = result.extractedText
                            lastSeen.set(result.extractedText)
                            status = "تمت قراءة وترجمة نص المشهد"
                            busy = false
                        }
                    } catch (error: Exception) {
                        withContext(Dispatchers.Main) { status = "تعذرت قراءة المشهد: ${error.message}"; busy = false }
                    }
                }
            }

            override fun onError(exception: androidx.camera.core.ImageCaptureException) {
                scope.launch(Dispatchers.Main) { busy = false; status = "فشل التقاط الصورة: ${exception.message}" }
            }
        })
    }

    AmbientBackground {
        Scaffold(
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                    Text("ترجمة الكاميرا المباشرة", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color.Transparent
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), borderColor = NeonCyan, borderAlpha = 0.3f) {
                    if (cameraAllowed) {
                        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().height(300.dp))
                    } else {
                        Column(Modifier.fillMaxWidth().height(180.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("إذن الكاميرا مطلوب", color = Color.White)
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("منح الإذن") }
                        }
                    }
                }
                Button(
                    onClick = { captureAndTranslate() },
                    enabled = cameraAllowed && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepSpace)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("التقاط وقراءة النص بكل اللغات")
                }
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), borderColor = NeonPurple, borderAlpha = 0.25f) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("النص المستخرج", color = NeonCyan, fontWeight = FontWeight.Bold)
                        Text(extractedText.ifBlank { "وجّه الكاميرا نحو نص مطبوع باللغة اللاتينية..." }, color = Color.White)
                        Divider(color = Color.White.copy(alpha = 0.12f))
                        Text("الترجمة · ${dialect.ifBlank { "لم تُحدد اللهجة" }}", color = NeonPurple, fontWeight = FontWeight.Bold)
                        Text(translatedText.ifBlank { "ستظهر الترجمة هنا بعد ثبات النص قليلاً." }, color = Color.White, lineHeight = 23.sp)
                    }
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NeonCyan)
                Text(status, color = TextSecondary, fontSize = 12.sp)
                Text("المعاينة المستمرة تتعرف على النصوص اللاتينية؛ زر الالتقاط يستخدم GPT-6 Luna لقراءة العربية وبقية النصوص أيضاً. لا تُحفظ الصور، وترجمة المشهد تحتاج إنترنت ومفتاح API.", color = TextSecondary, fontSize = 11.sp)
            }
        }
    }
}


private fun ImageProxy.toJpegBytes(): ByteArray? {
    val rawJpeg = if (format == ImageFormat.JPEG) {
        val buffer = planes[0].buffer.duplicate()
        ByteArray(buffer.remaining()).also { buffer.get(it) }
    } else {
        require(format == ImageFormat.YUV_420_888) { "صيغة إطار الكاميرا غير مدعومة." }
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val frameWidth = width
        val frameHeight = height
        val nv21 = ByteArray(frameWidth * frameHeight * 3 / 2)
        val yBuffer = yPlane.buffer.duplicate()
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()
        var outputIndex = 0
        for (row in 0 until frameHeight) {
            for (column in 0 until frameWidth) {
                nv21[outputIndex++] = yBuffer.get(row * yPlane.rowStride + column * yPlane.pixelStride)
            }
        }
        for (row in 0 until frameHeight / 2) {
            for (column in 0 until frameWidth / 2) {
                nv21[outputIndex++] = vBuffer.get(row * vPlane.rowStride + column * vPlane.pixelStride)
                nv21[outputIndex++] = uBuffer.get(row * uPlane.rowStride + column * uPlane.pixelStride)
            }
        }
        ByteArrayOutputStream().use { output ->
            val yuv = YuvImage(nv21, ImageFormat.NV21, frameWidth, frameHeight, null)
            check(yuv.compressToJpeg(Rect(0, 0, frameWidth, frameHeight), 88, output))
            output.toByteArray()
        }
    }
    val rotation = imageInfo.rotationDegrees
    if (rotation == 0) return rawJpeg
    val bitmap = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return rawJpeg
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    bitmap.recycle()
    return ByteArrayOutputStream().use { stream ->
        rotated.compress(Bitmap.CompressFormat.JPEG, 88, stream)
        rotated.recycle()
        stream.toByteArray()
    }
}

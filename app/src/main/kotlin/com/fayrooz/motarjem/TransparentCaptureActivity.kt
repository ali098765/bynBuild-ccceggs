package com.fayrooz.motarjem

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.fayrooz.motarjem.data.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.fayrooz.motarjem.core.service.AudioDubbingForegroundService

class TransparentCaptureActivity : ComponentActivity() {

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startDubbingService(result.resultCode, result.data!!)
        } else {
            Toast.makeText(this, "تم رفض إذن التقاط الشاشة", Toast.LENGTH_SHORT).show()
        }
        // Small delay to ensure foreground service transition completes before activity tear-down
        Handler(Looper.getMainLooper()).postDelayed({
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }, 200)
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            requestScreenCapture()
        } else {
            Toast.makeText(this, "يلزم منح إذن الصوت للترجمة", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val preferences = UserPreferencesRepository(applicationContext)
            if (preferences.apiKeyFlow.first().isBlank()) {
                Toast.makeText(this@TransparentCaptureActivity, "أدخل مفتاح OpenAI API من الإعدادات أولاً", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            if (preferences.targetDialectFlow.first().isBlank()) {
                Toast.makeText(this@TransparentCaptureActivity, "اختار اللهجة من الإعدادات أولاً", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            if (ContextCompat.checkSelfPermission(this@TransparentCaptureActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                requestScreenCapture()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun requestScreenCapture() {
        Toast.makeText(this, "وافق على نافذة النظام لالتقاط صوت الوسائط داخلياً؛ لا يتم حفظ الفيديو.", Toast.LENGTH_LONG).show()
        val mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
    }

    private fun startDubbingService(resultCode: Int, data: Intent) {
        val intent = Intent(this, AudioDubbingForegroundService::class.java).apply {
            action = AudioDubbingForegroundService.ACTION_START
            putExtra(AudioDubbingForegroundService.EXTRA_RESULT_CODE, resultCode)
            putExtra(AudioDubbingForegroundService.EXTRA_RESULT_DATA, data)
        }
        ContextCompat.startForegroundService(this, intent)
    }
}

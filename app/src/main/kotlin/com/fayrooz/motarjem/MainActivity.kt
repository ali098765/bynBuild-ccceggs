package com.fayrooz.motarjem

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.fayrooz.motarjem.core.service.AudioDubbingForegroundService
import com.fayrooz.motarjem.data.repository.UserPreferencesRepository
import com.fayrooz.motarjem.presentation.main.MainScreen
import com.fayrooz.motarjem.presentation.main.MainViewModel
import com.fayrooz.motarjem.presentation.main.MainViewModelFactory
import com.fayrooz.motarjem.presentation.settings.SettingsScreen
import com.fayrooz.motarjem.presentation.settings.SettingsViewModel
import com.fayrooz.motarjem.presentation.settings.SettingsViewModelFactory
import com.fayrooz.motarjem.presentation.translation.TextTranslationScreen
import com.fayrooz.motarjem.presentation.translation.CameraTranslationScreen

class MainActivity : ComponentActivity() {

    private lateinit var mainViewModel: MainViewModel
    
    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startDubbingService(result.resultCode, result.data!!)
        } else {
            Toast.makeText(this, "تم رفض إذن التقاط الشاشة", Toast.LENGTH_SHORT).show()
            mainViewModel.updateStatus("غير متصل")
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] == true
        if (audioGranted) {
            launchScreenCapture()
        } else {
            Toast.makeText(this, "يلزم منح إذن الصوت للمتابعة", Toast.LENGTH_SHORT).show()
            mainViewModel.updateStatus("غير متصل")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val repository = UserPreferencesRepository(applicationContext)
        
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                com.fayrooz.motarjem.ui.theme.FayroozTheme {
                    Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var currentScreen by remember { mutableStateOf("MAIN") }
                    
                    when (currentScreen) {
                        "MAIN" -> {
                            mainViewModel = viewModel(
                                factory = MainViewModelFactory(repository)
                            )
                            MainScreen(
                                viewModel = mainViewModel,
                                onNavigateToSettings = { currentScreen = "SETTINGS" },
                                onNavigateToTextTranslation = { currentScreen = "TEXT_TRANSLATION" },
                                onConnectClicked = { checkPermissionsAndConnect() },
                                onDisconnectClicked = { stopDubbingService() }
                            )
                        }
                        "TEXT_TRANSLATION" -> {
                            TextTranslationScreen(
                                onBack = { currentScreen = "MAIN" },
                                onOpenCamera = { currentScreen = "CAMERA_TRANSLATION" }
                            )
                        }
                        "CAMERA_TRANSLATION" -> {
                            CameraTranslationScreen(onBack = { currentScreen = "TEXT_TRANSLATION" })
                        }
                        "SETTINGS" -> {
                            val settingsViewModel: SettingsViewModel = viewModel(
                                factory = SettingsViewModelFactory(repository)
                            )
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onBack = { currentScreen = "MAIN" }
                            )
                        }
                    }
                }
            }
        }
    }
    }

    private fun checkPermissionsAndConnect() {
        lifecycleScope.launch {
            val preferences = UserPreferencesRepository(applicationContext)
            val apiKey = preferences.apiKeyFlow.first()
            if (apiKey.isBlank()) {
                Toast.makeText(this@MainActivity, "أدخل مفتاح OpenAI API من الإعدادات أولاً", Toast.LENGTH_LONG).show()
                mainViewModel.updateStatus("مفتاح OpenAI API مطلوب")
                return@launch
            }
            if (preferences.targetDialectFlow.first().isBlank()) {
                Toast.makeText(this@MainActivity, "اختار اللهجة من الإعدادات أولاً", Toast.LENGTH_LONG).show()
                mainViewModel.updateStatus("اختار اللهجة أولاً")
                return@launch
            }
            val permissionsToRequest = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            val missingPermissions = permissionsToRequest.filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missingPermissions.isEmpty()) launchScreenCapture()
            else {
                Toast.makeText(this@MainActivity, "إذن الصوت مطلوب لالتقاط صوت التطبيقات داخلياً وليس الميكروفون؛ والإشعارات لإظهار حالة الخدمة.", Toast.LENGTH_LONG).show()
                permissionLauncher.launch(missingPermissions.toTypedArray())
            }
        }
    }

    private fun launchScreenCapture() {
        Toast.makeText(this, "وافق على نافذة النظام للسماح بالتقاط صوت الوسائط؛ لا يتم حفظ الفيديو.", Toast.LENGTH_LONG).show()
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

    private fun stopDubbingService() {
        val intent = Intent(this, AudioDubbingForegroundService::class.java).apply {
            action = AudioDubbingForegroundService.ACTION_STOP
        }
        startService(intent) // stopService or passing ACTION_STOP is fine
        mainViewModel.updateStatus("غير متصل")
    }
}

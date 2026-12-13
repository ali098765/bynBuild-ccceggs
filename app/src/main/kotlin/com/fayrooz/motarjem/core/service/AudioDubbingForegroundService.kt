package com.fayrooz.motarjem.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.fayrooz.motarjem.core.audio.AudioCaptureManager
import com.fayrooz.motarjem.core.audio.AudioPlayerManager
import com.fayrooz.motarjem.core.audio.AudioUtils
import com.fayrooz.motarjem.core.network.FayroozLiveSessionManager
import com.fayrooz.motarjem.data.repository.DubbingSessionRepository
import com.fayrooz.motarjem.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AudioDubbingForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "fayrooz_dubbing_channel"
        private const val NOTIFICATION_ID = 101

        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "EXTRA_RESULT_DATA"
        private const val TAG = "FayroozDubbingService"

        // Delegated to DubbingSessionRepository for backward compatibility
        val isRunning: StateFlow<Boolean> get() = DubbingSessionRepository.isDubbingRunning
        val audioAmplitude: StateFlow<Float> get() = DubbingSessionRepository.audioAmplitude
    }

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled exception in serviceScope", throwable)
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + coroutineExceptionHandler)

    private var mediaProjection: MediaProjection? = null
    private var audioCaptureManager: AudioCaptureManager? = null
    private var audioPlayerManager: AudioPlayerManager? = null
    private var webSocketManager: FayroozLiveSessionManager? = null
    private var settingsObservationJob: Job? = null
    @Volatile private var isStopping = false
    @Volatile private var isDraining = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action

        when (action) {
            ACTION_START -> {
                val notification = createNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    }
                    startForeground(NOTIFICATION_ID, notification, serviceType)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)

                if (resultCode != 0 && data != null) {
                    startDubbing(resultCode, data)
                }
            }
            ACTION_STOP -> {
                stopDubbing()
                if (!isDraining) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun startDubbing(resultCode: Int, data: Intent) {
        if (isStopping || isDraining) return
        DubbingSessionRepository.setDubbingRunning(true)
        DubbingSessionRepository.setConnectionStatus("جاري التهيئة...")
        DubbingSessionRepository.clearSubtitle()

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, data)
        if (projection == null) {
            Log.e(TAG, "Failed to get MediaProjection! ResultCode: $resultCode")
            DubbingSessionRepository.setConnectionStatus("تم رفض التقاط صوت الجهاز")
            DubbingSessionRepository.setDubbingRunning(false)
            return
        }

        // CRITICAL FOR ANDROID 14 (API 34): Register MediaProjection.Callback before starting capture
        val projectionCallback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "MediaProjection stopped by system")
                serviceScope.launch(Dispatchers.Main) {
                    try {
                        stopDubbing()
                        if (!isDraining) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error stopping dubbing from projection callback", e)
                    }
                }
            }
        }
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
        mediaProjection = projection

        serviceScope.launch {
            try {
                val repository = UserPreferencesRepository(applicationContext)

                val apiKey = repository.apiKeyFlow.first()
                val targetDialect = repository.targetDialectFlow.first()
                val voiceSelection = repository.voiceSelectionFlow.first()
                val femaleVoiceId = repository.femaleVoiceIdFlow.first()
                val maleVoiceId = repository.maleVoiceIdFlow.first()
                val preferredVoiceId = when (voiceSelection) {
                    "FEMALE" -> femaleVoiceId.ifBlank { "marin" }
                    "MALE" -> maleVoiceId.ifBlank { "marin" }
                    else -> "marin"
                }
                val selectedVoiceId = if (targetDialect == "اللهجة العراقية") preferredVoiceId else "marin"
                val selectedVoiceStyle = if (targetDialect == "اللهجة العراقية" && selectedVoiceId != "marin") voiceSelection else "DEFAULT"
                val volumeRatio = repository.volumeRatioFlow.first()
                val isDubbingMuted = repository.isDubbingMutedFlow.first()
                // Restore the user's exact original-audio mixer choices; never force mute
                // or reset the slider when the service starts again.
                val originalVolume = repository.originalVolumeFlow.first()
                val isOriginalMuted = repository.isOriginalMutedFlow.first()
                val dubbingMode = repository.dubbingModeFlow.first()
                val showDualSubtitles = repository.showDualSubtitlesFlow.first()
                DubbingSessionRepository.setBackgroundTransparency(repository.backgroundTransparencyFlow.first())
                DubbingSessionRepository.setSubtitleLines(repository.subtitleLinesFlow.first())
                DubbingSessionRepository.setSubtitleFontSize(repository.subtitleFontSizeFlow.first())
                DubbingSessionRepository.setSubtitleTextAlpha(repository.subtitleTextAlphaFlow.first())
                DubbingSessionRepository.setSubtitleTextColor(repository.subtitleTextColorFlow.first())
                DubbingSessionRepository.setSubtitleFontFamily(repository.subtitleFontFamilyFlow.first())
                DubbingSessionRepository.setSubtitleDisplayMode(repository.subtitleDisplayModeFlow.first())

                // Sync repository values into the active session
                DubbingSessionRepository.setDubbingVolume(volumeRatio)
                DubbingSessionRepository.setDubbingMuted(isDubbingMuted)
                DubbingSessionRepository.setOriginalVolumeRatio(originalVolume)
                DubbingSessionRepository.setOriginalMuted(isOriginalMuted)
                DubbingSessionRepository.setShowDualSubtitles(showDualSubtitles)
                DubbingSessionRepository.setDubbingMode(dubbingMode)

                val okHttpClient = OkHttpClient.Builder()
                    .pingInterval(15, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .build()

                webSocketManager = FayroozLiveSessionManager(okHttpClient)

                // Keep the player ready so switching from subtitles-only to voice mode
                // during a session works without restarting capture.
                audioPlayerManager = AudioPlayerManager(applicationContext)
                audioPlayerManager?.start()
                audioPlayerManager?.setDubbingAudio(volumeRatio, isDubbingMuted)
                audioPlayerManager?.setOriginalMediaAudio(originalVolume, isOriginalMuted)

                var activeDubbingMode = dubbingMode
                var activeDialect = targetDialect
                var activeVoiceId = selectedVoiceId
                var activeVoiceStyle = selectedVoiceStyle
                var preferredVoice = preferredVoiceId
                var preferredVoiceStyle = voiceSelection

                webSocketManager?.onStatusChanged = { status ->
                    DubbingSessionRepository.setConnectionStatus(status)
                    if (status.startsWith("فشل الاتصال") || status.startsWith("خطأ بالمحرك") ||
                        status.startsWith("تعذر بدء جلسة") || status.startsWith("تعذر قراءة استجابة") ||
                        status.startsWith("تعذر إرسال إطار الصوت")) {
                        serviceScope.launch(Dispatchers.Main) {
                            if (!isStopping) {
                                stopDubbing()
                                if (!isDraining) {
                                    stopForeground(STOP_FOREGROUND_REMOVE)
                                    stopSelf()
                                }
                            }
                        }
                    }
                }

                webSocketManager?.onTextMessageReceived = { textDelta ->
                    // Apply every translated text delta immediately; no artificial delay or coroutine hop.
                    if (activeDubbingMode != UserPreferencesRepository.MODE_AUDIO_ONLY) {
                        DubbingSessionRepository.appendSubtitleText(textDelta)
                    }
                }

                webSocketManager?.onSourceTextReceived = { sourceChunk ->
                    if (activeDubbingMode != UserPreferencesRepository.MODE_AUDIO_ONLY) {
                        DubbingSessionRepository.appendSourceSubtitleText(sourceChunk)
                    }
                }

                val sessionManager = requireNotNull(webSocketManager)
                sessionManager.onSessionFinished = {
                    serviceScope.launch(Dispatchers.Main) {
                        audioPlayerManager?.awaitPlaybackDrain(3000L)
                        audioPlayerManager?.stop()
                        audioPlayerManager = null
                        sessionManager.disconnect(false)
                        if (webSocketManager === sessionManager) webSocketManager = null
                        if (isDraining) {
                            isDraining = false
                            DubbingSessionRepository.setDubbingRunning(false)
                            DubbingSessionRepository.setConnectionStatus("غير متصل")
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        } else if (!isStopping) {
                            stopDubbing()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }

                webSocketManager?.onBinaryMessageReceived = { audioChunk ->
                    if (activeDubbingMode != UserPreferencesRepository.MODE_SUBTITLE_ONLY) {
                        audioPlayerManager?.playAudioData(audioChunk)
                    }
                }

                webSocketManager?.connect(
                    apiKey = apiKey,
                    dialect = targetDialect,
                    voiceId = selectedVoiceId,
                    voiceStyle = selectedVoiceStyle
                )

                // Dynamic observation for audio controls and settings
                settingsObservationJob?.cancel()
                settingsObservationJob = serviceScope.launch {
                    launch { repository.backgroundTransparencyFlow.collect { DubbingSessionRepository.setBackgroundTransparency(it) } }
                    launch { repository.subtitleLinesFlow.collect { DubbingSessionRepository.setSubtitleLines(it) } }
                    launch { repository.subtitleFontSizeFlow.collect { DubbingSessionRepository.setSubtitleFontSize(it) } }
                    launch { repository.subtitleTextAlphaFlow.collect { DubbingSessionRepository.setSubtitleTextAlpha(it) } }
                    launch { repository.subtitleTextColorFlow.collect { DubbingSessionRepository.setSubtitleTextColor(it) } }
                    launch { repository.subtitleFontFamilyFlow.collect { DubbingSessionRepository.setSubtitleFontFamily(it) } }
                    launch { repository.subtitleDisplayModeFlow.collect { DubbingSessionRepository.setSubtitleDisplayMode(it) } }
                    // 1. Reactive dubbing volume updates
                    launch {
                        kotlinx.coroutines.flow.combine(
                            DubbingSessionRepository.dubbingVolume,
                            DubbingSessionRepository.isDubbingMuted
                        ) { vol, muted -> Pair(vol, muted) }.collect { (vol, muted) ->
                            audioPlayerManager?.setDubbingAudio(vol, muted)
                        }
                    }

                    // 2. Reactive original media volume & ducking updates
                    launch {
                        kotlinx.coroutines.flow.combine(
                            DubbingSessionRepository.originalVolumeRatio,
                            DubbingSessionRepository.isOriginalMuted
                        ) { ratio, muted -> Pair(ratio, muted) }.collect { (ratio, muted) ->
                            audioPlayerManager?.setOriginalMediaAudio(ratio, muted)
                        }
                    }

                    // 4. Real-time dubbing mode switching without dropping WebSocket
                    launch {
                        repository.dubbingModeFlow.collect { newMode ->
                            activeDubbingMode = newMode
                            DubbingSessionRepository.setDubbingMode(newMode)
                        }
                    }

                    // Reconnect only when the selected output dialect changes.
                    launch {
                        repository.targetDialectFlow.collect { newDialect ->
                            if (newDialect != activeDialect) {
                                activeDialect = newDialect
                                audioPlayerManager?.clearPendingAudio()
                                activeVoiceId = if (newDialect == "اللهجة العراقية") preferredVoice else "marin"
                                activeVoiceStyle = if (newDialect == "اللهجة العراقية" && preferredVoice != "marin") preferredVoiceStyle else "DEFAULT"
                                webSocketManager?.disconnect()
                                webSocketManager?.connect(
                                    apiKey = repository.apiKeyFlow.first(),
                                    dialect = newDialect,
                                    voiceId = activeVoiceId,
                                    voiceStyle = activeVoiceStyle
                                )
                            }
                        }
                    }

                    // Reconnect when the user changes the generated voice.
                    launch {
                        combine(
                            repository.voiceSelectionFlow,
                            repository.femaleVoiceIdFlow,
                            repository.maleVoiceIdFlow
                        ) { selection, female, male ->
                            val id = when (selection) {
                                "FEMALE" -> female.ifBlank { "marin" }
                                "MALE" -> male.ifBlank { "marin" }
                                else -> "marin"
                            }
                            id to selection
                        }.distinctUntilChanged().collect { (newVoiceId, newVoiceStyle) ->
                            preferredVoice = newVoiceId
                            preferredVoiceStyle = newVoiceStyle
                            val resolvedVoiceId = if (activeDialect == "اللهجة العراقية") newVoiceId else "marin"
                            val resolvedVoiceStyle = if (activeDialect == "اللهجة العراقية" && resolvedVoiceId != "marin") newVoiceStyle else "DEFAULT"
                            if (resolvedVoiceId != activeVoiceId || resolvedVoiceStyle != activeVoiceStyle) {
                                activeVoiceId = resolvedVoiceId
                                activeVoiceStyle = resolvedVoiceStyle
                                audioPlayerManager?.clearPendingAudio()
                                webSocketManager?.disconnect()
                                webSocketManager?.connect(
                                    apiKey = repository.apiKeyFlow.first(),
                                    dialect = activeDialect,
                                    voiceId = resolvedVoiceId,
                                    voiceStyle = resolvedVoiceStyle
                                )
                            }
                        }
                    }
                }

                audioCaptureManager = AudioCaptureManager()
                val appUid = applicationInfo.uid

                mediaProjection?.let { projection ->
                    audioCaptureManager?.startCapture(
                        projection,
                        appUid,
                        onAudioData = { pcmData ->
                            webSocketManager?.sendAudioData(pcmData)
                            val currentAmp = DubbingSessionRepository.audioAmplitude.value
                            val newAmp = AudioUtils.processPcmAmplitude(pcmData, currentAmp)
                            DubbingSessionRepository.setAudioAmplitude(newAmp)
                        },
                        onError = { message -> DubbingSessionRepository.setConnectionStatus(message) }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during dubbing session startup", e)
                DubbingSessionRepository.setConnectionStatus("حدث خطأ: ${e.message}")
            }
        }
    }

    private fun stopDubbing() {
        if (isStopping) return
        isStopping = true
        DubbingSessionRepository.resetSession()

        audioCaptureManager?.stopCapture()
        audioCaptureManager = null

        val activeSocket = webSocketManager
        val willDrain = activeSocket?.finish() == true
        isDraining = willDrain
        if (willDrain) {
            DubbingSessionRepository.setDubbingRunning(true)
            DubbingSessionRepository.setConnectionStatus("جاري إنهاء آخر مقطع صوتي...")
            // Let the provider flush its final audio deltas through session.closed.
            Handler(Looper.getMainLooper()).postDelayed({
                serviceScope.launch(Dispatchers.Main) {
                    if (webSocketManager === activeSocket) {
                        activeSocket?.disconnect()
                        webSocketManager = null
                        audioPlayerManager?.awaitPlaybackDrain(1000L)
                        audioPlayerManager?.stop()
                        audioPlayerManager = null
                        if (isDraining) {
                            isDraining = false
                            DubbingSessionRepository.setDubbingRunning(false)
                            DubbingSessionRepository.setConnectionStatus("غير متصل")
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }, 15000L)
        } else {
            audioPlayerManager?.stop()
            audioPlayerManager = null
            activeSocket?.disconnect()
            webSocketManager = null
        }

        settingsObservationJob?.cancel()
        settingsObservationJob = null

        mediaProjection?.stop()
        mediaProjection = null
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        if (DubbingSessionRepository.isDubbingRunning.value) stopDubbing()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "فيروز مترجم · الترجمة المباشرة"
            val descriptionText = "التقاط صوت الجهاز وإرساله للترجمة المباشرة"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, com.fayrooz.motarjem.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            this, 0, intent, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, AudioDubbingForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = android.app.PendingIntent.getService(
            this, 1, stopIntent, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("FAYROOZ MOTARJEM")
            .setContentText("الترجمة المباشرة تعمل")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", stopPendingIntent)
            .setOngoing(true)
            .build()
        }
}

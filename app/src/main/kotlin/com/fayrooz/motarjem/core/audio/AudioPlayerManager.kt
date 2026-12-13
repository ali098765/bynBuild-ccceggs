package com.fayrooz.motarjem.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch

class AudioPlayerManager(private val context: Context) {
    private var audioTrack: AudioTrack? = null
    private var audioManager: AudioManager? = null

    private val playerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    // Keep only a short live window. If the translation service produces audio slower than playback,
    // discard the oldest queued chunks rather than speaking far behind the video.
    private val audioChannel = Channel<ByteArray>(capacity = 4)
    private val pendingChunkCount = AtomicInteger(0)
    private var playbackJob: Job? = null

    private var initialMusicVolume: Int = -1
    private var baseMusicVolume: Int = 15
    private var maxMusicVolume: Int = 15

    companion object {
        private const val TAG = "AudioPlayerManager"
        private const val SAMPLE_RATE = 24000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_OUT_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    @Volatile private var currentVolume: Float = 1.0f
    @Volatile private var isDubbingMuted: Boolean = false
    fun start() {
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        
        try {
            initialMusicVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
            maxMusicVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
            baseMusicVolume = if (initialMusicVolume > 0) initialMusicVolume else (maxMusicVolume * 0.7f).toInt().coerceAtLeast(1)
        } catch (e: Exception) {
            Log.w(TAG, "Could not query STREAM_MUSIC volume", e)
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
            


        val minBufferSize = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = maxOf(minBufferSize, 2048)

        val audioFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(CHANNEL_CONFIG)
            .setEncoding(AUDIO_FORMAT)
            .build()

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        audioTrack?.play()

        playbackJob = playerScope.launch {
            for (chunk in audioChannel) {
                try {
                    if (!isDubbingMuted && currentVolume > 0.01f) {
                        // AudioTrack applies the selected output gain; keep PCM samples unchanged.
                        audioTrack?.write(chunk, 0, chunk.size)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error writing audio chunk", e)
                } finally {
                    pendingChunkCount.decrementAndGet()
                }
            }
        }
    }

    fun playAudioData(data: ByteArray) {
        if (data.isEmpty()) return
        // Non-blocking bounded queue: replace the oldest queued chunk when playback falls behind.
        pendingChunkCount.incrementAndGet()
        if (!audioChannel.trySend(data).isSuccess) {
            pendingChunkCount.decrementAndGet()
            if (audioChannel.tryReceive().isSuccess) pendingChunkCount.decrementAndGet()
            pendingChunkCount.incrementAndGet()
            if (!audioChannel.trySend(data).isSuccess) pendingChunkCount.decrementAndGet()
        }
    }

    suspend fun awaitPlaybackDrain(timeoutMs: Long = 3000L) {
        withTimeoutOrNull(timeoutMs) {
            while (pendingChunkCount.get() > 0) delay(20)
        }
    }

    fun clearPendingAudio() {
        while (audioChannel.tryReceive().isSuccess) pendingChunkCount.decrementAndGet()
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (e: Exception) {
            Log.w(TAG, "Could not flush queued translated audio", e)
        }
    }

    fun setDubbingAudio(volume: Float, isMuted: Boolean) {
        currentVolume = volume.coerceIn(0f, 1f)
        isDubbingMuted = isMuted
        val targetHardwareVolume = if (isMuted) 0f else volume.coerceIn(0f, 1f)
        try {
            audioTrack?.setVolume(targetHardwareVolume)
        } catch (e: Exception) {
            Log.e(TAG, "Error setting dubbing volume", e)
        }
    }

    fun setOriginalMediaAudio(volumeRatio: Float, isMuted: Boolean) {
        try {
            val baseVol = baseMusicVolume
            val targetVolume = if (isMuted) {
                0
            } else {
                (baseVol * volumeRatio.coerceIn(0f, 1f)).toInt().coerceIn(0, maxMusicVolume)
            }
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Error adjusting STREAM_MUSIC volume", e)
        }
    }

    fun stop() {
        // Restore original system music volume
        if (initialMusicVolume >= 0) {
            try {
                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, initialMusicVolume, 0)
            } catch (e: Exception) {
                Log.w(TAG, "Error restoring STREAM_MUSIC volume", e)
            }
        }

        playbackJob?.cancel()
        playbackJob = null
        playerScope.cancel()



        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping audioTrack", e)
        }
        audioTrack = null
    }
}

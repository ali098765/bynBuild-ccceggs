package com.fayrooz.motarjem.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for the real-time dubbing session state.
 * Decouples the Android Service lifecycle from UI components (MainScreen, OverlayWidget).
 */
object DubbingSessionRepository {

    private val _isDubbingRunning = MutableStateFlow(false)
    val isDubbingRunning: StateFlow<Boolean> = _isDubbingRunning.asStateFlow()

    private val _audioAmplitude = MutableStateFlow(0f)
    val audioAmplitude: StateFlow<Float> = _audioAmplitude.asStateFlow()

    private val _connectionStatus = MutableStateFlow("غير متصل")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    // Live translated subtitle text
    private val _liveSubtitleText = MutableStateFlow("")
    val liveSubtitleText: StateFlow<String> = _liveSubtitleText.asStateFlow()

    // Live source audio transcript text (for dual subtitle display)
    private val _liveSourceSubtitleText = MutableStateFlow("")
    val liveSourceSubtitleText: StateFlow<String> = _liveSourceSubtitleText.asStateFlow()

    private val _isSubtitleOverlayVisible = MutableStateFlow(true)
    val isSubtitleOverlayVisible: StateFlow<Boolean> = _isSubtitleOverlayVisible.asStateFlow()

    // Real-time audio mixer session controls
    private val _dubbingVolume = MutableStateFlow(1.0f)
    val dubbingVolume: StateFlow<Float> = _dubbingVolume.asStateFlow()

    private val _isDubbingMuted = MutableStateFlow(false)
    val isDubbingMuted: StateFlow<Boolean> = _isDubbingMuted.asStateFlow()

    private val _originalVolumeRatio = MutableStateFlow(0.30f)
    val originalVolumeRatio: StateFlow<Float> = _originalVolumeRatio.asStateFlow()

    private val _isOriginalMuted = MutableStateFlow(false)
    val isOriginalMuted: StateFlow<Boolean> = _isOriginalMuted.asStateFlow()

    private val _showDualSubtitles = MutableStateFlow(false)
    val showDualSubtitles: StateFlow<Boolean> = _showDualSubtitles.asStateFlow()
    private val _dubbingMode = MutableStateFlow("HYBRID")
    val dubbingMode: StateFlow<String> = _dubbingMode.asStateFlow()

    private val _backgroundTransparency = MutableStateFlow(0f)
    val backgroundTransparency: StateFlow<Float> = _backgroundTransparency.asStateFlow()
    private val _subtitleLines = MutableStateFlow(3)
    val subtitleLines: StateFlow<Int> = _subtitleLines.asStateFlow()
    private val _subtitleFontSize = MutableStateFlow(16f)
    val subtitleFontSize: StateFlow<Float> = _subtitleFontSize.asStateFlow()
    private val _subtitleTextAlpha = MutableStateFlow(1f)
    private val _subtitleTextColor = MutableStateFlow("WHITE")
    val subtitleTextColor: StateFlow<String> = _subtitleTextColor.asStateFlow()
    private val _subtitleFontFamily = MutableStateFlow("SANS")
    val subtitleFontFamily: StateFlow<String> = _subtitleFontFamily.asStateFlow()
    val subtitleTextAlpha: StateFlow<Float> = _subtitleTextAlpha.asStateFlow()
    private val _subtitleDisplayMode = MutableStateFlow("TRANSLATION")
    val subtitleDisplayMode: StateFlow<String> = _subtitleDisplayMode.asStateFlow()

    fun setBackgroundTransparency(value: Float) { _backgroundTransparency.value = value.coerceIn(0f, 100f) }
    fun setSubtitleLines(value: Int) {
        val lines = value.coerceIn(1, 8)
        _subtitleLines.value = lines
        _liveSubtitleText.value = keepLastSubtitleLines(_liveSubtitleText.value, lines)
        _liveSourceSubtitleText.value = keepLastSubtitleLines(_liveSourceSubtitleText.value, lines)
    }
    fun setSubtitleFontSize(value: Float) { _subtitleFontSize.value = value.coerceIn(10f, 32f) }
    fun setSubtitleTextAlpha(value: Float) { _subtitleTextAlpha.value = value.coerceIn(0f, 1f) }
    fun setSubtitleTextColor(value: String) { _subtitleTextColor.value = value.takeIf { it in setOf("WHITE", "CYAN", "YELLOW", "PURPLE", "GREEN") } ?: "WHITE" }
    fun setSubtitleFontFamily(value: String) { _subtitleFontFamily.value = value.takeIf { it in setOf("SANS", "SERIF", "MONO", "CURSIVE") } ?: "SANS" }
    fun setSubtitleDisplayMode(value: String) { _subtitleDisplayMode.value = value }
    fun setDubbingMode(value: String) {
        _dubbingMode.value = value.takeIf { it in setOf("HYBRID", "AUDIO_ONLY") } ?: "HYBRID"
    }

    fun setDubbingRunning(running: Boolean) {
        _isDubbingRunning.value = running
        if (!running) {
            _audioAmplitude.value = 0f
            _connectionStatus.value = "غير متصل"
            clearSubtitle()
        }
    }

    fun setAudioAmplitude(amplitude: Float) {
        _audioAmplitude.value = amplitude
    }

    fun setConnectionStatus(status: String) {
        _connectionStatus.value = status
    }

    /** GPT-Live transcript deltas are append-only. Append verbatim so a real
     * repeated word is never mistaken for a duplicate network update. */
    fun appendSubtitleText(textChunk: String) {
        if (textChunk.isEmpty()) return
        _liveSubtitleText.value = appendSubtitleDelta(_liveSubtitleText.value, textChunk)
    }

    fun appendSourceSubtitleText(textChunk: String) {
        if (textChunk.isEmpty()) return
        _liveSourceSubtitleText.value = appendSubtitleDelta(_liveSourceSubtitleText.value, textChunk)
    }

    private fun appendSubtitleDelta(previous: String, delta: String): String {
        val trimmedEnd = delta.trimEnd()
        val endsSentence = trimmedEnd.lastOrNull()?.let { it in setOf('.', '!', '?', '؟', '。', '！', '？') } == true
        val joined = previous + delta + if (endsSentence) "\n" else ""
        return keepLastSubtitleLines(joined, _subtitleLines.value).takeLast(1600)
    }

    private fun keepLastSubtitleLines(value: String, count: Int): String {
        val hasTrailingBreak = value.endsWith('\n')
        val content = value.trimEnd('\n')
        if (content.isEmpty()) return ""
        val lines = content.split('\n').takeLast(count).joinToString("\n")
        return if (hasTrailingBreak) "$lines\n" else lines
    }

    fun clearSubtitle() {
        _liveSubtitleText.value = ""
        _liveSourceSubtitleText.value = ""
    }

    fun toggleSubtitleOverlayVisibility() {
        _isSubtitleOverlayVisible.value = !_isSubtitleOverlayVisible.value
    }

    fun setSubtitleOverlayVisibility(visible: Boolean) {
        _isSubtitleOverlayVisible.value = visible
    }

    fun setDubbingVolume(volume: Float) {
        _dubbingVolume.value = volume.coerceIn(0f, 1f)
    }

    fun toggleDubbingMute() {
        _isDubbingMuted.value = !_isDubbingMuted.value
    }

    fun setDubbingMuted(muted: Boolean) {
        _isDubbingMuted.value = muted
    }

    fun setOriginalVolumeRatio(ratio: Float) {
        _originalVolumeRatio.value = ratio.coerceIn(0f, 1f)
    }

    fun toggleOriginalMute() {
        _isOriginalMuted.value = !_isOriginalMuted.value
    }

    fun setOriginalMuted(muted: Boolean) {
        _isOriginalMuted.value = muted
    }

    fun setShowDualSubtitles(show: Boolean) {
        _showDualSubtitles.value = show
    }

    fun resetSession() {
        _isDubbingRunning.value = false
        _audioAmplitude.value = 0f
        _connectionStatus.value = "غير متصل"
        clearSubtitle()
    }
}

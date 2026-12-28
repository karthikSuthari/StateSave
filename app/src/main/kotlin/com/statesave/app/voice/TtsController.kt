package com.statesave.app.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.statesave.app.data.Snapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

sealed interface TtsUiState {
    data object Initializing : TtsUiState
    data class Ready(val voiceLabel: String, val languageCode: String = "en") : TtsUiState
    data class Speaking(val voiceLabel: String, val languageCode: String = "en") : TtsUiState
    data class OfflineVoiceMissing(val languageLabel: String = "English") : TtsUiState
    data object Unavailable : TtsUiState
}

/**
 * Offline-only Android TextToSpeech controller.
 * Matches an installed offline voice for the snapshot language (en / hi / te) with
 * !isNetworkConnectionRequired — never uses cloud TTS.
 */
class TtsController(context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow<TtsUiState>(TtsUiState.Initializing)
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    private var ttsReady = false
    private var activeVoice: Voice? = null
    private var activeLanguageCode: String = "en"
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            mainHandler.post {
                if (status != TextToSpeech.SUCCESS) {
                    _state.value = TtsUiState.Unavailable
                    return@post
                }
                ttsReady = true
                selectOfflineVoice(activeLanguageCode)
            }
        }.apply {
            setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            val label = activeVoice?.name ?: languageDisplayName(activeLanguageCode)
                            _state.value = TtsUiState.Speaking(label, activeLanguageCode)
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { restoreReadyState() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { restoreReadyState() }
                    }
                },
            )
        }
    }

    fun prepareLanguage(languageCode: String) {
        val baseLang = normalizeBaseLang(languageCode)
        activeLanguageCode = baseLang
        if (ttsReady) {
            selectOfflineVoice(baseLang)
        }
    }

    private fun selectOfflineVoice(languageCode: String): Voice? {
        val engine = tts ?: return null
        val baseLang = normalizeBaseLang(languageCode)
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val chosen = voices
            .filter { it.locale.language.equals(baseLang, ignoreCase = true) && !it.isNetworkConnectionRequired }
            .sortedWith(
                compareByDescending<Voice> { it.locale.country.equals("IN", ignoreCase = true) }
                    .thenByDescending { it.quality },
            )
            .firstOrNull()

        activeLanguageCode = baseLang
        if (chosen == null) {
            activeVoice = null
            _state.value = TtsUiState.OfflineVoiceMissing(languageDisplayName(baseLang))
            return null
        }

        activeVoice = chosen
        engine.language = chosen.locale ?: Locale.Builder().setLanguage(baseLang).setRegion("IN").build()
        engine.voice = chosen
        engine.setSpeechRate(0.98f)
        _state.value = TtsUiState.Ready(chosen.name, baseLang)
        return chosen
    }

    private fun restoreReadyState() {
        val voice = activeVoice
        _state.value = if (voice != null) {
            TtsUiState.Ready(voice.name, activeLanguageCode)
        } else {
            TtsUiState.OfflineVoiceMissing(languageDisplayName(activeLanguageCode))
        }
    }

    fun speakSnapshot(snapshot: Snapshot) {
        speakText(buildNarration(snapshot), snapshot.language, "resume_${snapshot.id}")
    }

    fun speakText(text: String, languageCode: String = "en", utteranceId: String = "speak_note") {
        val engine = tts ?: return
        val chosen = selectOfflineVoice(languageCode) ?: return
        val clean = text.trim()
        if (clean.isEmpty()) return
        val rc = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (rc == TextToSpeech.SUCCESS) {
            _state.value = TtsUiState.Speaking(chosen.name, normalizeBaseLang(languageCode))
        } else {
            _state.value = TtsUiState.Unavailable
        }
    }

    fun stop() {
        tts?.stop()
        if (ttsReady) restoreReadyState()
    }

    fun buildNarration(snapshot: Snapshot): String = buildString {
        append(snapshot.title.trim().trimEnd('.')).append(". ")
        append(snapshot.summary.trim().trimEnd('.')).append(". ")
        if (snapshot.unknowns.isNotEmpty()) {
            append("Unconfirmed details to double check: ")
            append(snapshot.unknowns.take(2).joinToString(". ") { it.trim().trimEnd('.') }).append(". ")
        }
        if (snapshot.nextSteps.isNotEmpty()) {
            append("Next steps: ")
            snapshot.nextSteps.take(4).forEachIndexed { index, step ->
                append("Step ").append(index + 1).append(": ").append(step.trim().trimEnd('.')).append(". ")
            }
        }
    }.trim()

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun normalizeBaseLang(code: String): String =
        code.trim().lowercase().substringBefore('-').ifEmpty { "en" }

    private fun languageDisplayName(code: String): String = when (normalizeBaseLang(code)) {
        "hi" -> "Hindi"
        "te" -> "Telugu"
        else -> "English"
    }
}

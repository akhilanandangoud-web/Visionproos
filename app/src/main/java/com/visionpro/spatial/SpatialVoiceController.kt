package com.visionpro.spatial

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

class SpatialVoiceController(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onCommand: (String) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null

    fun startOnce() {
        handler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onStatus("Voice service unavailable"); return@post
            }
            stop()
            onStatus("🎙 Listening…")
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            sr = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { onStatus("🎙 Speak command…") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { onStatus("Processing…") }
                override fun onError(error: Int) { onStatus("Tap 🎙 to speak") }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    if (!text.isNullOrBlank()) { onStatus("🎙 $text"); onCommand(text) }
                    else onStatus("Didn't catch that")
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN").toLanguageTag())
            }
            recognizer.startListening(intent)
        }
    }

    fun stop() {
        handler.post { try { sr?.destroy() } catch (_: Throwable) {}; sr = null }
    }
}

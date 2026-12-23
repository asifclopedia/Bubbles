package com.asif.bubbles

import android.content.Context
import android.os.SystemClock
import android.speech.tts.TextToSpeech

class VoiceSpeaker(context: Context) {
    private var ready = false
    private var last = emptySet<String>()
    private var echoUntil = 0L
    private val tts = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }

    val speaking: Boolean get() = tts.isSpeaking

    private fun words(text: String) = text.lowercase().split(Regex("\\W+")).filter { it.isNotEmpty() }

    fun speak(message: String) {
        if (!ready) return
        last = words(message).toSet()
        echoUntil = SystemClock.uptimeMillis() + 3000
        tts.speak(message.take(600), TextToSpeech.QUEUE_FLUSH, null, "bubbles")
    }

    /** True when the microphone is probably hearing our own voice. */
    fun isEcho(heard: String): Boolean {
        if (speaking) echoUntil = SystemClock.uptimeMillis() + 2000
        if (SystemClock.uptimeMillis() > echoUntil) return false
        val said = words(heard)
        return said.isNotEmpty() && said.count { it in last } >= said.size * 0.6
    }

    fun stop() { tts.stop(); echoUntil = 0 }
    fun shutdown() = tts.shutdown()
}

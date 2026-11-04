package com.leitorpdf.mobile

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import kotlin.math.min

// aqui é a leitura em voz alta
class TtsController(context: Context, private val listener: Listener) {

    enum class State { IDLE, SPEAKING, PAUSED }

    interface Listener {
        fun onReady()
        fun onWord(start: Int, end: Int)
        fun onFinished()
        fun onState(state: State)
        fun onTtsError(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var gen = 0
    private var text = ""
    private var pos = 0
    private var rate = 1.0f
    private var pendingStart: (() -> Unit)? = null

    var ready = false
        private set
    var state = State.IDLE
        private set

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) setup()
                else listener.onTtsError("O motor de voz do Android não está disponível neste aparelho.")
            }
        }
    }

    private fun setup() {
        val t = tts ?: return
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val id = parse(utteranceId) ?: return
                main.post {
                    if (id.gen == gen && state == State.SPEAKING) {
                        pos = id.base + start
                        listener.onWord(id.base + start, id.base + end)
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                val id = parse(utteranceId) ?: return
                main.post {
                    if (id.gen == gen && id.last && state == State.SPEAKING) {
                        setState(State.IDLE)
                        listener.onFinished()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val id = parse(utteranceId) ?: return
                main.post {
                    if (id.gen == gen && state != State.IDLE) {
                        setState(State.IDLE)
                        listener.onTtsError("Erro ao falar o texto.")
                    }
                }
            }
        })
        t.setLanguage(Locale("pt", "BR"))
        t.setSpeechRate(rate)
        ready = true
        listener.onReady()
        pendingStart?.invoke()
        pendingStart = null
    }

    // aqui lista as vozes instaladas
    fun voices(): List<Voice> = try {
        (tts?.voices ?: emptySet())
            .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy({ it.locale.language != "pt" }, { it.locale.toString() }, { it.name }))
    } catch (e: Exception) {
        emptyList()
    }

    fun setVoice(voice: Voice) {
        try { tts?.setVoice(voice) } catch (_: Exception) {}
        restartIfSpeaking()
    }

    fun setRate(r: Float) {
        rate = r
        tts?.setSpeechRate(r)
        restartIfSpeaking()
    }

    // aqui começa a falar
    fun speak(t: String, from: Int = 0) {
        if (!ready) {
            pendingStart = { speak(t, from) }
            return
        }
        val engine = tts ?: return
        gen++
        engine.stop()
        text = t
        pos = from
        val parts = chunks(t, from)
        if (parts.isEmpty()) {
            setState(State.IDLE)
            listener.onFinished()
            return
        }
        parts.forEachIndexed { i, (s, e) ->
            val id = "$gen|$s|${if (i == parts.size - 1) 1 else 0}"
            engine.speak(t.substring(s, e), TextToSpeech.QUEUE_ADD, null, id)
        }
        setState(State.SPEAKING)
    }

    // aqui pausa
    fun pause() {
        if (state != State.SPEAKING) return
        gen++
        tts?.stop()
        setState(State.PAUSED)
    }

    // aqui continua
    fun resume() {
        if (state == State.PAUSED) speak(text, pos)
    }

    fun stop() {
        gen++
        pendingStart = null
        tts?.stop()
        if (state != State.IDLE) setState(State.IDLE)
    }

    fun shutdown() {
        gen++
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ready = false
    }

    private fun restartIfSpeaking() {
        if (state == State.SPEAKING) speak(text, pos)
    }

    private fun setState(s: State) {
        if (s != state) {
            state = s
            listener.onState(s)
        }
    }

    private class Id(val gen: Int, val base: Int, val last: Boolean)

    private fun parse(id: String?): Id? {
        val p = id?.split("|") ?: return null
        if (p.size != 3) return null
        return Id(p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2] == "1")
    }

    private fun chunks(t: String, from: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var s = from
        while (s < t.length) {
            var e = min(s + MAX_CHUNK, t.length)
            if (e < t.length) {
                val sp = t.lastIndexOf(' ', e)
                if (sp > s) e = sp + 1
            }
            if (t.substring(s, e).isNotBlank()) out.add(s to e)
            s = e
        }
        return out
    }

    private companion object {
        const val MAX_CHUNK = 1500
    }
}

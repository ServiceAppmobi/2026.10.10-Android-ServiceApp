package pl.mobilemanagement.izarzadca.receptionist

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Android bidirectional voice client for Gemini 4 Live (v1beta).
 * Captures 16kHz PCM16 mic audio with hardware AEC -> streams via OkHttp WebSocket
 * -> plays 24kHz PCM16 voice output with instant barge-in interruption handling.
 */
class GeminiLiveVoiceClient {

    enum class State { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

    var onStateChanged: ((State, String?) -> Unit)? = null
    var onTranscript: ((isAI: Boolean, text: String) -> Unit)? = null
    var onSpeakingChanged: ((isAISpeaking: Boolean) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    private val wsClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var audioTrack: AudioTrack? = null
    private var recordThread: Thread? = null

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
    }

    /** Pause microphone transmission and local AI playback without ending the live session. */
    fun setPaused(isPaused: Boolean) {
        paused.set(isPaused)
        try {
            if (isPaused) {
                audioTrack?.pause()
                audioTrack?.flush()
            } else if (running.get()) {
                audioTrack?.play()
            }
        } catch (_: Exception) { }
    }

    @SuppressLint("MissingPermission")
    fun start(token: ReceptionistApi.LiveTokenResponse) {
        stop()
        running.set(true)
        paused.set(false)
        notifyState(State.CONNECTING, null)

        try {
            initAudio()
        } catch (e: Exception) {
            notifyState(State.ERROR, "Audio init failed: ${e.message}")
            stop()
            return
        }

        val request = Request.Builder().url(token.webSocketUrl).build()
        webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                sendSetup(ws, token)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerMessage(ws, text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (running.get()) {
                    notifyState(State.ERROR, t.message ?: "WebSocket connection failed")
                    stop()
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (running.get()) {
                    stop()
                }
            }
        })
    }

    fun stop() {
        running.set(false)
        paused.set(false)
        try { webSocket?.close(1000, "ended") } catch (_: Exception) {}
        webSocket = null

        try { recordThread?.interrupt() } catch (_: Exception) {}
        recordThread = null

        try {
            echoCanceler?.release()
        } catch (_: Exception) {}
        echoCanceler = null

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null

        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null

        notifyState(State.DISCONNECTED, null)
    }

    @SuppressLint("MissingPermission")
    private fun initAudio() {
        val inRate = 16000
        val inBuf = maxOf(
            AudioRecord.getMinBufferSize(inRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
            3200
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            inRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            inBuf
        )
        audioRecord = rec
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
        }

        val outRate = 24000
        val outBuf = maxOf(
            AudioTrack.getMinBufferSize(outRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
            4800
        )
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(outRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(outBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack?.play()
    }

    private fun startMicCapture(ws: WebSocket) {
        val rec = audioRecord ?: return
        rec.startRecording()
        recordThread = Thread {
            val buf = ByteArray(3200) // ~100ms at 16kHz 16-bit mono
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0 && !muted.get() && !paused.get()) {
                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val msg = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject()
                                .put("data", b64)
                                .put("mimeType", "audio/pcm;rate=16000")
                        )
                    )
                    ws.send(msg.toString())
                }
            }
        }.apply {
            name = "GeminiLiveMicCapture"
            start()
        }
    }

    private fun sendSetup(ws: WebSocket, token: ReceptionistApi.LiveTokenResponse) {
        val setup = JSONObject().put(
            "setup",
            JSONObject()
                .put("model", token.model)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put(
                            "speechConfig",
                            JSONObject()
                                .put(
                                    "voiceConfig",
                                    JSONObject().put(
                                        "prebuiltVoiceConfig",
                                        JSONObject().put("voiceName", token.voiceName)
                                    )
                                )
                                .put("languageCode", token.voiceLanguage)
                        )
                )
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", token.systemInstruction))
                    )
                )
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
        )
        ws.send(setup.toString())
    }

    private fun handleServerMessage(ws: WebSocket, text: String) {
        val json = try { JSONObject(text) } catch (_: Exception) { return }

        if (json.has("setupComplete")) {
            notifyState(State.CONNECTED, null)
            startMicCapture(ws)
            val greet = JSONObject().put(
                "realtimeInput",
                JSONObject().put("text", "The call just connected. Greet the caller warmly now.")
            )
            ws.send(greet.toString())
            return
        }

        val serverContent = json.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            try {
                audioTrack?.pause()
                audioTrack?.flush()
                if (!paused.get()) audioTrack?.play()
            } catch (_: Exception) {}
            mainHandler.post { onSpeakingChanged?.invoke(false) }
        }

        serverContent.optJSONObject("inputTranscription")?.optString("text")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            mainHandler.post { onTranscript?.invoke(false, it) }
        }

        serverContent.optJSONObject("outputTranscription")?.optString("text")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            mainHandler.post { onTranscript?.invoke(true, it) }
        }

        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                val b64 = inlineData.optString("data", "")
                if (b64.isNotEmpty()) {
                    val pcm24k = Base64.decode(b64, Base64.DEFAULT)
                    mainHandler.post { onSpeakingChanged?.invoke(true) }
                    if (!paused.get()) audioTrack?.write(pcm24k, 0, pcm24k.size)
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            mainHandler.post { onSpeakingChanged?.invoke(false) }
        }
    }

    private fun notifyState(state: State, error: String?) {
        mainHandler.post { onStateChanged?.invoke(state, error) }
    }
}

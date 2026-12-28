package pl.mobilemanagement.izarzadca.receptionist

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import com.google.gson.Gson
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Real-time Live Voice Test screen on Android connecting the microphone to Gemini 4 Live
 * via the Elastic Beanstalk ephemeral token endpoint.
 */
class ReceptionistLiveCallActivity : AppCompatActivity() {

    private companion object {
        const val REQ_RECORD_AUDIO = 4091
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val voiceClient = GeminiLiveVoiceClient()

    private lateinit var statusLabel: TextView
    private lateinit var transcriptContainer: LinearLayout
    private lateinit var transcriptScroll: ScrollView
    private lateinit var muteBtn: Button
    private lateinit var pauseBtn: Button
    private lateinit var takeoverBtn: Button
    private lateinit var timerLabel: TextView
    private val timerHandler = Handler(Looper.getMainLooper())
    private var elapsedSeconds = 0
    private var isPaused = false
    private var isCallEnded = false
    private var isTakenOver = false
    private var isMuted = false
    private val transcriptLines = mutableListOf<ReceptionistApi.TranscriptLine>()
    private val timerTick = object : Runnable {
        override fun run() {
            if (!isPaused) elapsedSeconds++
            timerLabel.text = String.format(java.util.Locale.getDefault(), "%02d:%02d", elapsedSeconds / 60, elapsedSeconds % 60)
            timerHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ReceptionistStrings.liveCallTitle
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            val p = dp(16)
            setPadding(p, p, p, dp(24))
        }

        statusLabel = TextView(this).apply {
            text = ReceptionistStrings.connecting
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(16))
        }
        root.addView(statusLabel)
        timerLabel = TextView(this).apply {
            text = "00:00"
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(timerLabel)

        transcriptScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        transcriptContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        transcriptScroll.addView(transcriptContainer)
        root.addView(transcriptScroll)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        muteBtn = makeControlButton(ReceptionistStrings.mute, "#334155") {
            isMuted = !isMuted
            voiceClient.setMuted(isMuted)
            muteBtn.text = if (isMuted) ReceptionistStrings.unmute else ReceptionistStrings.mute
        }
        pauseBtn = makeControlButton("Pause", "#334155") {
            isPaused = !isPaused
            voiceClient.setPaused(isPaused)
            pauseBtn.text = if (isPaused) "Resume" else "Pause"
            statusLabel.text = if (isPaused) "Paused" else if (isTakenOver) "You are talking" else "Connected"
        }
        takeoverBtn = makeControlButton("Take over", "#4C1D95") {
            if (!isTakenOver) {
                isTakenOver = true
                takeoverBtn.text = "You are talking"
                statusLabel.text = "You are talking"
                appendBubble(false, "I am taking over the call.")
            }
        }
        val endBtn = makeControlButton(ReceptionistStrings.endCall, "#1D4ED8") {
            isCallEnded = true
            voiceClient.stop()
            statusLabel.text = "Call ended"
            isPaused = true
            pauseBtn.isEnabled = false
            takeoverBtn.isEnabled = false
            muteBtn.isEnabled = false
            timerHandler.removeCallbacks(timerTick)
            openLocalCallSummary()
        }
        controls.addView(muteBtn, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(8) })
        controls.addView(pauseBtn, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(8) })
        controls.addView(endBtn, LinearLayout.LayoutParams(0, dp(50), 1f))
        root.addView(controls)
        val takeoverRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        takeoverRow.addView(takeoverBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(takeoverRow)

        setContentView(root)
        wireVoiceCallbacks()
        timerHandler.postDelayed(timerTick, 1000L)
        ensureMicPermissionAndStart()
    }

    override fun onSupportNavigateUp(): Boolean {
        isCallEnded = true
        voiceClient.stop()
        finish()
        return true
    }

    override fun onDestroy() {
        isCallEnded = true
        super.onDestroy()
        voiceClient.stop()
        timerHandler.removeCallbacks(timerTick)
        scope.cancel()
    }

    private fun wireVoiceCallbacks() {
        voiceClient.onStateChanged = { state, error ->
            if (isCallEnded) return@onStateChanged
            when (state) {
                GeminiLiveVoiceClient.State.CONNECTING -> {
                    if (!isPaused) statusLabel.text = ReceptionistStrings.connecting
                }
                GeminiLiveVoiceClient.State.CONNECTED -> {
                    if (!isPaused) statusLabel.text = if (isTakenOver) "You are talking" else ReceptionistStrings.connected
                }
                GeminiLiveVoiceClient.State.ERROR -> {
                    statusLabel.text = ReceptionistStrings.connectionError + (error ?: "check network / server availability")
                }
                GeminiLiveVoiceClient.State.DISCONNECTED -> {
                    if (!isPaused) statusLabel.text = ReceptionistStrings.disconnected
                }
            }
        }
        voiceClient.onSpeakingChanged = { isAI ->
            if (!isCallEnded && !isPaused) statusLabel.text = if (isTakenOver) "You are talking" else if (isAI) ReceptionistStrings.aiSpeaking else ReceptionistStrings.listening
        }
        voiceClient.onTranscript = { isAI, text ->
            if (isCallEnded) return@onTranscript
            transcriptLines.add(
                ReceptionistApi.TranscriptLine(
                    speaker = if (isAI) "ai" else "customer",
                    role = if (isAI) "assistant" else "user",
                    text = text
                )
            )
            appendBubble(isAI, text)
        }
    }

    private fun ensureMicPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
            return
        }
        startLiveSession()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startLiveSession()
            } else {
                Toast.makeText(this, ReceptionistStrings.microphonePermission, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun startLiveSession() {
        scope.launch {
            try {
                ReceptionistApi.provisionTenantIfNeeded(this@ReceptionistLiveCallActivity)
                val token = ReceptionistApi.requestLiveToken(this@ReceptionistLiveCallActivity)
                voiceClient.start(token)
            } catch (e: Exception) {
                statusLabel.text = ReceptionistStrings.serverConnectionFailed + e.message
            }
        }
    }

    private fun openLocalCallSummary() {
        val now = Date()
        val record = ReceptionistApi.CallRecord(
            id = "local-live-" + System.currentTimeMillis(),
            name = "Live session",
            service = "AI Receptionist",
            time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now),
            dateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(now),
            status = "answered",
            duration = String.format(Locale.getDefault(), "%02d:%02d", elapsedSeconds / 60, elapsedSeconds % 60),
            summary = "Local live-session transcript. This record has not been saved to the server.",
            transcript = transcriptLines.toList()
        )
        startActivity(
            Intent(this, ReceptionistCallSummaryActivity::class.java)
                .putExtra(ReceptionistCallSummaryActivity.EXTRA_CALL_JSON, Gson().toJson(record))
        )
        finish()
    }

    private fun appendBubble(isAI: Boolean, text: String) {
        val tv = TextView(this).apply {
            this.text = (if (isAI) ReceptionistStrings.sofia else ReceptionistStrings.you) + text
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (isAI) "#1E3A8A" else "#334155"))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        transcriptContainer.addView(tv)
        transcriptScroll.post { transcriptScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeControlButton(label: String, bgHex: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { onClick() }
        }
}

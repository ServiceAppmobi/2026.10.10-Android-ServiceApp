package pl.mobilemanagement.izarzadca.receptionist

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
    private var isMuted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Połączenie na żywo (Gemini 4 Live)"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            val p = dp(16)
            setPadding(p, p, p, dp(24))
        }

        statusLabel = TextView(this).apply {
            text = "Łączenie z Gemini 4 Live..."
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(16))
        }
        root.addView(statusLabel)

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
        muteBtn = makeControlButton("Wycisz mikrofon", "#334155") {
            isMuted = !isMuted
            voiceClient.setMuted(isMuted)
            muteBtn.text = if (isMuted) "Włącz mikrofon" else "Wycisz mikrofon"
        }
        val endBtn = makeControlButton("Zakończ", "#DC2626") {
            voiceClient.stop()
            finish()
        }
        controls.addView(muteBtn, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(8) })
        controls.addView(endBtn, LinearLayout.LayoutParams(0, dp(50), 1f))
        root.addView(controls)

        setContentView(root)
        wireVoiceCallbacks()
        ensureMicPermissionAndStart()
    }

    override fun onSupportNavigateUp(): Boolean {
        voiceClient.stop()
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceClient.stop()
        scope.cancel()
    }

    private fun wireVoiceCallbacks() {
        voiceClient.onStateChanged = { state, error ->
            when (state) {
                GeminiLiveVoiceClient.State.CONNECTING -> statusLabel.text = "Łączenie z Gemini 4 Live..."
                GeminiLiveVoiceClient.State.CONNECTED -> statusLabel.text = "🟢 Połączono z Sofią (Gemini 4 Live) — mów teraz"
                GeminiLiveVoiceClient.State.ERROR -> {
                    statusLabel.text = "Błąd połączenia: ${error ?: "sprawdź sieć / wdrożenie backendu"}"
                }
                GeminiLiveVoiceClient.State.DISCONNECTED -> statusLabel.text = "Rozłączono"
            }
        }
        voiceClient.onSpeakingChanged = { isAI ->
            statusLabel.text = if (isAI) "🔊 Sofia mówi..." else "🎙 Słucham..."
        }
        voiceClient.onTranscript = { isAI, text ->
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
                Toast.makeText(this, "Wymagane uprawnienie mikrofonu do rozmowy na żywo.", Toast.LENGTH_LONG).show()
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
                statusLabel.text = "Nie udało się połączyć z serwerem: ${e.message}"
            }
        }
    }

    private fun appendBubble(isAI: Boolean, text: String) {
        val tv = TextView(this).apply {
            this.text = (if (isAI) "Sofia: " else "Ty: ") + text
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

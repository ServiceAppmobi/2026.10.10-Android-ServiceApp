package pl.mobilemanagement.izarzadca.receptionist

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Full call-summary screen matching the iOS Receptionist call detail flow. */
class ReceptionistCallSummaryActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var call: ReceptionistApi.CallRecord? = null
    private var player: MediaPlayer? = null
    private lateinit var statusLabel: TextView
    private lateinit var statusButton: Button
    private lateinit var recordingButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ReceptionistStrings.tr(ReceptionistStrings.tr("Call summary", "Podsumowanie połączenia", "Resumo da chamada", "Resumen de llamada", "Anrufzusammenfassung", "Résumé de l’appel"), "Podsumowanie połączenia", "Resumo da chamada", "Resumen de llamada")
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val restoredCallJson = savedInstanceState?.getString(STATE_CALL_JSON)
            ?: intent.getStringExtra(EXTRA_CALL_JSON)
        call = runCatching {
            Gson().fromJson(restoredCallJson, ReceptionistApi.CallRecord::class.java)
        }.getOrNull()
        val record = call
        if (record == null) {
            Toast.makeText(this, ReceptionistStrings.tr("Could not open call details.", "Nie udało się otworzyć szczegółów połączenia.", "Não foi possível abrir os detalhes da chamada.", "No se pudieron abrir los detalles de la llamada.", "Anrufdetails konnten nicht geöffnet werden.", "Impossible d’ouvrir les détails de l’appel."), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(245, 247, 250)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = card()
        header.addView(label(record.name.ifBlank { record.phone ?: ReceptionistStrings.tr("Caller", "Dzwoniący", "Pessoa que ligou", "Persona que llama", "Anrufer", "Appelant") }, 20f, true, "#111827"))
        header.addView(label(
            listOf(record.service, record.dateLabel, record.time, record.duration)
                .filterNotNull().filter { it.isNotBlank() }.joinToString(" • "),
            13f, false, "#6B7280"
        ))
        statusLabel = label(statusText(record.status), 13f, true, "#1D4ED8")
        statusLabel.setPadding(0, dp(10), 0, 0)
        header.addView(statusLabel)
        root.addView(header)

        record.phone?.takeIf { it.isNotBlank() }?.let {
            val phone = card()
            phone.addView(label(ReceptionistStrings.tr("Phone", "Telefon", "Telefone", "Teléfono", "Telefon", "Téléphone"), 12f, false, "#6B7280"))
            phone.addView(label(it, 16f, true, "#111827"))
            root.addView(phone)
        }

        record.summary?.takeIf { it.isNotBlank() }?.let {
            val summary = card()
            summary.addView(label(ReceptionistStrings.tr("Summary", "Podsumowanie", "Resumo", "Resumen", "Zusammenfassung", "Résumé"), 15f, true, "#111827"))
            summary.addView(label(it, 14f, false, "#374151"))
            root.addView(summary)
        }

        record.calendarNote?.takeIf { it.isNotBlank() }?.let {
            val calendar = card()
            calendar.addView(label(ReceptionistStrings.tr("Calendar", "Kalendarz", "Calendário", "Calendario", "Kalender", "Calendrier"), 15f, true, "#111827"))
            calendar.addView(label(it, 14f, false, "#374151"))
            root.addView(calendar)
        }

        val transcript = card()
        transcript.addView(label(ReceptionistStrings.tr("Call transcript", "Transkrypcja rozmowy", "Transcrição da chamada", "Transcripción de la llamada", "Gesprächstranskript", "Transcription de l’appel"), 15f, true, "#111827"))
        val lines = record.transcript.orEmpty()
        if (lines.isEmpty()) {
            transcript.addView(label(ReceptionistStrings.tr("No transcript available.", "Brak dostępnej transkrypcji.", "Não há transcrição disponível.", "No hay transcripción disponible.", "Kein Transkript verfügbar.", "Aucune transcription disponible."), 13f, false, "#6B7280"))
        } else {
            lines.forEach { entry ->
                val speaker = if (entry.speaker.equals("ai", true) || entry.role.equals("assistant", true)) "Sofia" else ReceptionistStrings.tr("Customer", "Klient", "Cliente", "Cliente", "Kunde", "Client")
                transcript.addView(label("Sofia/klient: " + entry.text, 13f, false, "#374151").apply {
                    text = "$speaker: " + entry.text
                    setPadding(0, dp(5), 0, dp(5))
                })
            }
        }
        root.addView(transcript)

        recordingButton = button(
            ReceptionistStrings.tr("Play call recording", ReceptionistStrings.tr("Play recording", "Odtwórz nagranie", "Reproduzir gravação", "Reproducir grabación", "Aufnahme abspielen", "Lire l’enregistrement"), "Reproduzir gravação", "Reproducir grabación"),
            "#EFF6FF", "#1D4ED8"
        ) { playRecording(record.recordingUrl) }
        recordingButton.isEnabled = !record.recordingUrl.isNullOrBlank()
        recordingButton.alpha = if (recordingButton.isEnabled) 1f else 0.5f
        root.addView(recordingButton)

        statusButton = button(
            ReceptionistStrings.tr("Change call status", ReceptionistStrings.tr("Change call status", "Zmień status połączenia", "Alterar estado da chamada", "Cambiar estado de la llamada", "Anrufstatus ändern", "Modifier le statut de l’appel"), "Alterar status", "Cambiar estado"),
            "#2563EB", "#FFFFFF"
        ) { changeStatus() }
        root.addView(statusButton)
    }

    private fun statusText(value: String): String = when (value.lowercase()) {
        "answered", "booked" -> ReceptionistStrings.tr("Booked / answered", ReceptionistStrings.tr("Booked / answered", "Zarezerwowano / odebrano", "Reservado / atendido", "Reservado / atendido", "Gebucht / beantwortet", "Réservé / répondu"), "Agendada / atendida", "Reservada / atendida")
        "callback" -> ReceptionistStrings.tr("Call back", ReceptionistStrings.tr("Call back", "Do oddzwonienia", "Ligar de volta", "Devolver llamada", "Rückruf", "À rappeler"), "Retornar ligação", "Devolver llamada")
        "missed" -> ReceptionistStrings.tr("Missed", ReceptionistStrings.tr("Missed", "Nieodebrane", "Não atendida", "Perdida", "Verpasst", "Manqué"), "Perdida", "Perdida")
        else -> value
    }

    private fun changeStatus() {
        val record = call ?: return
        val next = when (record.status.lowercase()) {
            "answered", "booked" -> "callback"
            "callback" -> "missed"
            else -> "answered"
        }
        statusButton.isEnabled = false
        scope.launch {
            try {
                ReceptionistApi.updateCallStatus(this@ReceptionistCallSummaryActivity, record.id, next)
                record.status = next
                statusLabel.text = statusText(next)
                Toast.makeText(this@ReceptionistCallSummaryActivity, ReceptionistStrings.tr("Status saved.", "Status zapisany.", "Estado guardado.", "Estado guardado.", "Status gespeichert.", "Statut enregistré."), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@ReceptionistCallSummaryActivity, ReceptionistStrings.tr("Could not change status: ", "Nie udało się zmienić statusu: ", "Não foi possível alterar o estado: ", "No se pudo cambiar el estado: ", "Status konnte nicht geändert werden: ", "Impossible de modifier le statut : ") + e.message, Toast.LENGTH_LONG).show()
            } finally {
                statusButton.isEnabled = true
            }
        }
    }

    private fun playRecording(url: String?) {
        if (url.isNullOrBlank()) return
        try {
            player?.release()
            recordingButton.isEnabled = false
            recordingButton.text = ReceptionistStrings.tr(ReceptionistStrings.tr("Loading recording…", "Ładowanie nagrania…", "A carregar a gravação…", "Cargando grabación…", "Aufnahme wird geladen…", "Chargement de l’enregistrement…"), "Ładowanie nagrania…", "Carregando gravação…", "Cargando grabación…")
            player = MediaPlayer().apply {
                setDataSource(this@ReceptionistCallSummaryActivity, Uri.parse(url))
                setOnPreparedListener {
                    it.start()
                    recordingButton.text = ReceptionistStrings.tr("Playing recording", ReceptionistStrings.tr("Playing recording", "Odtwarzanie nagrania", "A reproduzir a gravação", "Reproduciendo grabación", "Aufnahme wird abgespielt", "Lecture de l’enregistrement"), "Reproduzindo gravação", "Reproduciendo grabación")
                    recordingButton.isEnabled = true
                }
                setOnCompletionListener {
                    recordingButton.text = ReceptionistStrings.tr("Play call recording", ReceptionistStrings.tr("Play recording", "Odtwórz nagranie", "Reproduzir gravação", "Reproducir grabación", "Aufnahme abspielen", "Lire l’enregistrement"), "Reproduzir gravação", "Reproducir grabación")
                }
                setOnErrorListener { _, _, _ ->
                    recordingButton.text = ReceptionistStrings.tr("Recording unavailable", ReceptionistStrings.tr("Recording unavailable", "Nagranie niedostępne", "Gravação indisponível", "Grabación no disponible", "Aufnahme nicht verfügbar", "Enregistrement indisponible"), "Gravação indisponível", "Grabación no disponible")
                    recordingButton.isEnabled = true
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            recordingButton.isEnabled = true
            recordingButton.text = ReceptionistStrings.tr("Play call recording", ReceptionistStrings.tr("Play recording", "Odtwórz nagranie", "Reproduzir gravação", "Reproducir grabación", "Aufnahme abspielen", "Lire l’enregistrement"), "Reproduzir gravação", "Reproducir grabación")
            Toast.makeText(this, "Nagranie: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(14).toFloat()
        }
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun label(text: String, size: Float, bold: Boolean, color: String) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun button(text: String, backgroundColor: String, textColor: String, onClick: () -> Unit) =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            setTextColor(Color.parseColor(textColor))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(backgroundColor))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(10) }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onSaveInstanceState(outState: Bundle) {
        call?.let { outState.putString(STATE_CALL_JSON, Gson().toJson(it)) }
        super.onSaveInstanceState(outState)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    companion object {
        const val EXTRA_CALL_JSON = "receptionist_call_json"
        private const val STATE_CALL_JSON = "receptionist_call_state_json"
    }
}

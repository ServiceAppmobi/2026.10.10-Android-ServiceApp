package pl.mobilemanagement.izarzadca.receptionist

import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.gson.Gson
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.stripe.android.PaymentConfiguration
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult
import pl.mobilemanagement.izarzadca.BuildConfig
import androidx.appcompat.app.AlertDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.mobilemanagement.izarzadca.R
import pl.mobilemanagement.izarzadca.tabs.TabFragment

/**
 * Main "My Receptionist" tab fragment (1:1 parity with iOS ReceptionistViewController).
 * Auto-provisions tenant on Elastic Beanstalk, shows live mode controls, stats,
 * Gemini 4 Live voice test, Settings, Forwarding, Plans, and recent calls.
 */
class ReceptionistTabFragment : TabFragment() {

    private var scope: CoroutineScope? = null
    // Keep Stripe verification alive while PaymentSheet pauses this fragment.
    private val paymentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val paymentStateGson = Gson()
    private lateinit var rootContainer: LinearLayout
    private var realCalls: List<ReceptionistApi.CallRecord> = emptyList()
    private var realBookings: List<ReceptionistApi.BookingRecord> = emptyList()
    private var activeUsage: ReceptionistApi.Usage? = null
    private var isLoading = true
    private var loadFailed = false
    // Real HTTP error from the backend ("HTTP 401: ..."); null = offline.
    private var loadError: String? = null
    private var demoPlayer: MediaPlayer? = null
    private var demoPlayingScenario: Int? = null
    private var demoScenario: Int = 0
    private var receptionistPaymentSheet: PaymentSheet? = null
    private var pendingSubscriptionPlan: ReceptionistApi.Plan? = null
    private var pendingNativeSubscription: ReceptionistApi.NativeSubscription? = null
    private var receptionistPixDialog: AlertDialog? = null
    private var receptionistPixPlan: ReceptionistApi.Plan? = null
    private var receptionistPixSession: ReceptionistApi.PixSession? = null
    private var verifyingReceptionistPix = false
    private var verifyingReceptionistPixIntentId: String? = null
    private var creatingReceptionistPix = false
    private var nativeSubscriptionCheckoutInProgress = false
    private val receptionistPixHandler = Handler(Looper.getMainLooper())
    private val receptionistPixPoll = object : Runnable {
        override fun run() {
            if (receptionistPixDialog?.isShowing == true) {
                if (!verifyingReceptionistPix) verifyReceptionistPix(false)
                receptionistPixHandler.postDelayed(this, 5000L)
            }
        }
    }

    override fun getIconResource(): Int = R.drawable.ic_receptionist
    override fun getTitleResource(): Int = R.string.receptionist_tab_title
    override fun getLayout(): Int = R.layout.fragment_receptionist

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receptionistPaymentSheet = PaymentSheet(this, this::onNativePaymentSheetResult)
        savedInstanceState?.getString("receptionist_pending_plan")?.let { json ->
            runCatching { paymentStateGson.fromJson(json, ReceptionistApi.Plan::class.java) }
                .getOrNull()?.let { pendingSubscriptionPlan = it }
        }
        savedInstanceState?.getString("receptionist_pending_subscription")?.let { json ->
            runCatching { paymentStateGson.fromJson(json, ReceptionistApi.NativeSubscription::class.java) }
                .getOrNull()?.let { pendingNativeSubscription = it }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingSubscriptionPlan?.let {
            outState.putString("receptionist_pending_plan", paymentStateGson.toJson(it))
        }
        pendingNativeSubscription?.let {
            outState.putString("receptionist_pending_subscription", paymentStateGson.toJson(it))
        }
        super.onSaveInstanceState(outState)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        rootContainer = view.findViewById(R.id.receptionist_root)
    }

    override fun onResume() {
        super.onResume()
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        activity?.setTitle(R.string.receptionist_tab_title)
        rebuild()
        loadRealData()
    }

    override fun onPause() {
        super.onPause()
        stopDemo()
        scope?.cancel()
        scope = null
    }

    override fun onDestroyView() {
        receptionistPixHandler.removeCallbacks(receptionistPixPoll)
        if (receptionistPixDialog?.isShowing == true) receptionistPixDialog?.dismiss()
        receptionistPixDialog = null
        receptionistPixPlan = null
        receptionistPixSession = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        paymentScope.cancel()
        super.onDestroy()
    }

    private fun loadRealData() {
        val ctx = context ?: return
        isLoading = true
        // Offline from the start: a paying user keeps paid state (no demo,
        // no paywall, no fake zero) from the last backend usage we cached.
        activeUsage = ReceptionistApi.getCachedUsage(ctx)
        if (ReceptionistApi.hasCachedPaidPlan(ctx)) {
            ReceptionistApi.purgeDemoData(ctx)
            stopDemo()
        }
        scope?.launch {
            try {
                ReceptionistApi.provisionTenantIfNeeded(ctx)
                val calls = try { ReceptionistApi.listCalls(ctx) } catch (_: Exception) { emptyList() }
                val bookings = try { ReceptionistApi.listBookings(ctx) } catch (_: Exception) { emptyList() }
                var usageError: Exception? = null
                val usage = try { ReceptionistApi.getUsage(ctx) } catch (e: Exception) {
                    usageError = e
                    null
                }
                realCalls = calls
                realBookings = bookings
                if (ReceptionistApi.isDeviceCalendarSyncEnabled(ctx) && ReceptionistCalendarSync.hasPermissions(ctx)) {
                    try {
                        withContext(Dispatchers.IO) {
                            ReceptionistCalendarSync.syncBookings(
                                ctx,
                                bookings,
                                ReceptionistApi.getVisitDuration(ctx),
                                ::parseBookingTime
                            )
                        }
                    } catch (_: Exception) {
                        // Calendar-provider failures must never block Receptionist data refresh.
                    }
                }
                // Keep cached paid usage when the refresh fails (offline).
                if (usage != null) activeUsage = usage
                loadFailed = usage == null
                // An HTTP answer is a server error, not "No connection".
                loadError = (usageError as? ReceptionistApi.HttpException)?.message
                // Paid subscription (active/trialing or running PIX month):
                // demo/test data disappears immediately, even with no real
                // calls yet — only real calendar entries, recorded calls
                // and contacts show from now on (empty states until then).
                if (usage?.hasPaidPlan == true) {
                    ReceptionistApi.purgeDemoData(ctx)
                    stopDemo()
                }
            } catch (e: Exception) {
                // Offline / backend deploying: keep tenant link and any
                // cached paid status; never fall back to demo/paywall/zero.
                // An HTTP answer keeps its real status/message for the card.
                loadFailed = true
                loadError = (e as? ReceptionistApi.HttpException)?.message
                if (activeUsage == null) activeUsage = ReceptionistApi.getCachedUsage(ctx)
                if (ReceptionistApi.hasCachedPaidPlan(ctx)) {
                    ReceptionistApi.purgeDemoData(ctx)
                    stopDemo()
                }
            } finally {
                isLoading = false
                if (isAdded) rebuild()
            }
        }
    }

    private fun syncMode(mode: String) {
        val ctx = context ?: return
        if (mode == "manual") {
            ReceptionistApi.setMode(ctx, mode)
            rebuild()
            scope?.launch {
                try {
                    ReceptionistApi.saveConfig(ctx, ReceptionistApi.buildConfigFromPrefs(ctx))
                } catch (_: Exception) {
                    Toast.makeText(ctx, ReceptionistStrings.syncFailed, Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        // Paid gate: Auto / Auto Calendar require an active paid subscription.
        scope?.launch {
            var usageFetchFailed = false
            var usageError: Exception? = null
            val usage = try { ReceptionistApi.getUsage(ctx) } catch (e: Exception) {
                usageFetchFailed = true
                usageError = e
                // Offline: fall back to cached paid status, no paywall.
                ReceptionistApi.getCachedUsage(ctx)
            }
            activeUsage = usage
            if (usage != null && usage.allowed && usage.plan != null && usage.plan != "free") {
                ReceptionistApi.setMode(ctx, mode)
                rebuild()
                try {
                    ReceptionistApi.saveConfig(ctx, ReceptionistApi.buildConfigFromPrefs(ctx))
                } catch (_: Exception) {
                    Toast.makeText(ctx, ReceptionistStrings.syncFailed, Toast.LENGTH_SHORT).show()
                }
            } else if (usageFetchFailed) {
                // Could not verify (offline) and no cached paid plan:
                // say so instead of showing the paywall as if unpaid.
                rebuild()
                Toast.makeText(
                    ctx,
                    (usageError as? ReceptionistApi.HttpException)?.message
                        ?: ReceptionistStrings.syncFailed,
                    Toast.LENGTH_LONG
                ).show()
            } else {
                rebuild()
                Toast.makeText(ctx, "A paid AI Receptionist subscription is required", Toast.LENGTH_LONG).show()
                showPlansDialog()
            }
        }
    }

    private fun rebuild() {
        val ctx = context ?: return
        rootContainer.removeAllViews()

        val mode = ReceptionistApi.getMode(ctx)
        val voice = ReceptionistApi.getVoiceName(ctx)

        // 1. Header Card
        val headerCard = makeCard()
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(makeLabel(ReceptionistStrings.title, 18f, true, "#111827"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val statusText = when (mode) {
            "manual" -> ReceptionistStrings.modeManual
            "calendar" -> ReceptionistStrings.modeCalendar
            else -> ReceptionistStrings.modeAuto
        }
        titleRow.addView(makeBadge(statusText, if (mode == "manual") "#1D4ED8" else "#1D4ED8", if (mode == "manual") "#EFF6FF" else "#EFF6FF"))
        headerCard.addView(titleRow)

        val fwdNum = ReceptionistApi.getForwardingNumber(ctx)
            ?: ReceptionistStrings.tr("Not configured", "Nie skonfigurowano", "Não configurado", "No configurado")
        headerCard.addView(makeLabel("Voice: $voice • Twilio: $fwdNum", 12f, false, "#6B7280").apply {
            setPadding(0, dp(6), 0, dp(10))
        })

        // Mode selector row
        val modeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "manual" to ReceptionistStrings.modeManual,
            "auto" to ReceptionistStrings.modeAuto,
            "calendar" to ReceptionistStrings.modeCalendar
        ).forEach { (key, label) ->
            val selected = mode == key
            val btn = makeChipButton(label, selected) { syncMode(key) }
            modeRow.addView(btn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        headerCard.addView(modeRow)
        rootContainer.addView(headerCard)

        if (loadFailed) {
            val offlineCard = makeCard()
            offlineCard.addView(makeLabel(
                loadError?.let { err ->
                    ReceptionistStrings.tr(
                        "Server error — $err. Showing last known data.",
                        "Błąd serwera — $err. Pokazuję ostatnie znane dane.",
                        "Erro do servidor — $err. Mostrando os últimos dados conhecidos.",
                        "Error del servidor — $err. Mostrando los últimos datos conocidos."
                    )
                } ?: ReceptionistStrings.tr(
                    "Offline — showing last known data.",
                    "Brak połączenia — pokazuję ostatnie znane dane.",
                    "Sem conexão — mostrando os últimos dados conhecidos.",
                    "Sin conexión — mostrando los últimos datos conocidos."
                ), 13f, false, "#1D4ED8"))
            rootContainer.addView(offlineCard)
        }

        // 2. Stats Card
        val statsCard = makeCard()
        val statsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val usageText = activeUsage?.let { "${it.minutesLeft} min" } ?: "—"
        statsRow.addView(makeStatTile(ReceptionistStrings.callsLabel, "${realCalls.size}"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsRow.addView(makeStatTile(ReceptionistStrings.bookingsLabel, "${realBookings.size}"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsRow.addView(makeStatTile(ReceptionistStrings.remainingLabel, usageText), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsCard.addView(statsRow)
        rootContainer.addView(statsCard)

        // 3. Upcoming bookings — Android previously counted bookings but did not show them.
        val bookingsCard = makeCard()
        bookingsCard.addView(makeLabel("Nadchodzące rezerwacje", 16f, true, "#111827"))
        bookingsCard.addView(spacer(8))
        if (realBookings.isEmpty()) {
            bookingsCard.addView(makeLabel("Brak rezerwacji. Potwierdzone wizyty pojawią się tutaj.", 13f, false, "#6B7280"))
        } else {
            realBookings.sortedBy { it.startsAt }.take(10).forEach { booking ->
                bookingsCard.addView(makeBookingRow(booking))
            }
        }
        rootContainer.addView(bookingsCard)

        // 4. Action Buttons Card
        val actionsCard = makeCard()
        // Paid/live: no demo test call, real data only.
        if (!ReceptionistApi.isDemoPurged(ctx)) {
            actionsCard.addView(makeActionButton(ReceptionistStrings.btnLiveCall, "#2563EB", "#FFFFFF") {
                startActivity(Intent(ctx, ReceptionistLiveCallActivity::class.java))
            })
            actionsCard.addView(spacer(8))
        }
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnSettings, "#EFF6FF", "#1D4ED8") {
            startActivity(Intent(ctx, ReceptionistSettingsActivity::class.java))
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnForwarding, "#EFF6FF", "#111827") {
            showForwardingDialog()
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnPlans, "#EFF6FF", "#111827") {
            showPlansDialog()
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(
            ReceptionistStrings.tr("Help & setup guide", "Pomoc i instrukcja konfiguracji", "Ajuda e configuração", "Ayuda y configuración"),
            "#EFF6FF", "#1D4ED8"
        ) {
            showHelpDialog()
        })
        actionsCard.addView(spacer(8))
        if (ReceptionistApi.deviceCountry().equals("BR", ignoreCase = true)) {
            actionsCard.addView(makeActionButton(
                ReceptionistStrings.tr(
                    "Pay once with PIX QR",
                    "Zapłać jednorazowo przez PIX QR",
                    "Pagar uma vez com PIX QR",
                    "Pagar una vez con PIX QR"
                ), "#EFF6FF", "#1D4ED8"
            ) {
                showPixQrPlansDialog()
            })
        }
        rootContainer.addView(actionsCard)

        // 4. Languages & Demo Recordings Card
        rootContainer.addView(makeLanguagesDemoCard())

        // 5. Recent Calls Card
        val callsCard = makeCard()
        callsCard.addView(makeLabel(ReceptionistStrings.recentCalls, 16f, true, "#111827"))
        callsCard.addView(spacer(8))
        if (isLoading && realCalls.isEmpty()) {
            callsCard.addView(makeLabel("Ładowanie połączeń z Elastic Beanstalk...", 13f, false, "#6B7280"))
        } else if (realCalls.isEmpty()) {
            callsCard.addView(makeLabel(
                if (ReceptionistApi.isDemoPurged(ctx))
                    "Brak jeszcze połączeń. Prawdziwe rozmowy odebrane przez Recepcjonistkę pojawią się tutaj."
                else
                    "Brak jeszcze połączeń. Kliknij „Połączenie na żywo”, aby przetestować naturalny głos Sofii (Gemini 4 Live), lub ustaw przekierowanie Twilio.",
                13f, false, "#6B7280"
            ))
        } else {
            realCalls.take(15).forEach { call ->
                callsCard.addView(makeCallRow(call))
            }
        }
        rootContainer.addView(callsCard)
    }

    private fun makeBookingRow(booking: ReceptionistApi.BookingRecord): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(10)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F9FAFB"))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        row.addView(makeLabel(booking.callerName.ifBlank { "Klient" }, 14f, true, "#111827"))
        row.addView(makeLabel(
            "${booking.startsAt} • ${booking.status}",
            12f, false, "#6B7280"
        ))
        booking.callerPhone.takeIf { it.isNotBlank() }?.let {
            row.addView(makeLabel(it, 12f, false, "#374151"))
        }
        val addCalendar = makeActionButton("Dodaj do kalendarza", "#EFF6FF", "#1D4ED8") {
            val start = parseBookingTime(booking.startsAt)
            if (start == null) {
                Toast.makeText(ctx, "Nieprawidłowa data rezerwacji.", Toast.LENGTH_LONG).show()
            } else {
                val duration = ReceptionistApi.getVisitDuration(ctx).coerceAtLeast(15)
                val intent = Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, start + duration * 60_000L)
                    .putExtra(android.provider.CalendarContract.Events.TITLE, "ServiceApp — ${booking.callerName}")
                    .putExtra(android.provider.CalendarContract.Events.DESCRIPTION,
                        listOfNotNull(booking.callerPhone.takeIf { it.isNotBlank() }, booking.callerEmail, booking.notes)
                            .joinToString("\n"))
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(ctx, "Brak aplikacji kalendarza.", Toast.LENGTH_LONG).show()
                }
            }
        }
        row.addView(addCalendar)
        return row
    }

    private fun parseBookingTime(raw: String): Long? {
        val value = raw.trim()
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (pattern in patterns) {
            try {
                val parser = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
                    isLenient = false
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                parser.parse(value)?.let { return it.time }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun makeCallRow(call: ReceptionistApi.CallRecord): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(10)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F9FAFB"))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(makeLabel(call.name.ifBlank { call.phone ?: "Caller" }, 14f, true, "#111827"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val (bg, fg) = when (call.status) {
            "missed" -> "#EFF6FF" to "#1D4ED8"
            "callback" -> "#EFF6FF" to "#1D4ED8"
            else -> "#EFF6FF" to "#1D4ED8"
        }
        top.addView(makeBadge(call.status, fg, bg))
        row.addView(top)
        row.addView(makeLabel("${call.service} • ${call.dateLabel} • ${call.duration ?: ""}", 12f, false, "#6B7280"))
        call.summary?.takeIf { it.isNotBlank() }?.let {
            row.addView(makeLabel(it, 12f, false, "#374151").apply { setPadding(0, dp(4), 0, 0) })
        }
        row.setOnClickListener { showCallDetails(call) }
        return row
    }

    private fun showCallDetails(call: ReceptionistApi.CallRecord) {
        val ctx = context ?: return
        val intent = Intent(ctx, ReceptionistCallSummaryActivity::class.java)
            .putExtra(ReceptionistCallSummaryActivity.EXTRA_CALL_JSON, Gson().toJson(call))
        startActivity(intent)
    }

    private fun showHelpDialog() {
        val ctx = context ?: return
        val message = ReceptionistStrings.tr(
            """
            1. Choose a call mode: I answer sends calls to your phone; Auto lets AI answer after the ring delay; Auto-Calendar lets AI book visits on your schedule and requires a paid plan.

            2. Configure the receptionist: select a Gemini voice and preview it, set the greeting, business services, prices, working hours and supported languages, then enter the transfer phone number.

            3. Activate call forwarding: open Forwarding Codes, choose unanswered calls or all calls, dial the carrier code from your phone, then call your business number from another phone and use Verify Forwarding. Disable Forwarding shows the carrier deactivation code.

            4. Calendar and notifications: connect Google Calendar for server-side bookings. Device calendar sync copies confirmed bookings to this phone. SMS confirmations, WhatsApp summaries and push alerts are controlled in Settings.

            5. Plans: card subscriptions use Stripe. PIX in Brazil is a one-time payment with manual renewal. Auto and Auto-Calendar require an active paid plan.

            Recent calls include caller details, summaries, transcripts and recordings when provided by the service. Open a call to play its recording or change its status.
            """.trimIndent(),
            """
            1. Wybierz tryb: Odbieram sam przekazuje połączenia na Twój telefon; Automat pozwala AI odbierać po ustawionym opóźnieniu; Auto-Kalendarz pozwala AI rezerwować wizyty według grafiku i wymaga płatnego pakietu.

            2. Skonfiguruj recepcjonistkę: wybierz i odsłuchaj głos Gemini, ustaw powitanie, usługi, ceny, godziny pracy i języki, a następnie podaj numer do przekierowania.

            3. Włącz przekierowanie: otwórz Kody przekierowania, wybierz brak odpowiedzi lub wszystkie połączenia, wybierz kod operatora na swoim telefonie, a potem zadzwoń na numer firmowy z innego telefonu i użyj opcji Sprawdź przekierowanie. Opcja Wyłącz przekierowanie pokazuje kod dezaktywacji.

            4. Kalendarz i powiadomienia: połącz Google Calendar dla rezerwacji serwerowych. Synchronizacja kalendarza telefonu kopiuje potwierdzone wizyty do tego urządzenia. Potwierdzenia SMS, podsumowania WhatsApp i powiadomienia push ustawisz w Ustawieniach.

            5. Pakiety: subskrypcje kartą obsługuje Stripe. PIX w Brazylii jest płatnością jednorazową z ręcznym odnowieniem. Tryby Automat i Auto-Kalendarz wymagają aktywnego płatnego pakietu.

            Ostatnie połączenia zawierają dane klienta, podsumowania, transkrypcje i nagrania, jeśli usługa je udostępnia. Otwórz połączenie, aby odtworzyć nagranie lub zmienić status.
            """.trimIndent(),
            """
            1. Escolha o modo: Eu atendo encaminha as chamadas para seu telefone; Automático permite que a IA atenda após o atraso; Auto-Agenda permite reservas conforme o horário e exige plano pago.

            2. Configure a recepcionista: escolha e ouça a voz Gemini, configure saudação, serviços, preços, horário, idiomas e telefone de transferência.

            3. Ative o encaminhamento: abra os códigos, escolha chamadas não atendidas ou todas as chamadas, disque o código da operadora e teste ligando de outro telefone. A opção Desativar mostra o código de cancelamento.

            4. Calendário e notificações: conecte o Google Calendar para reservas no servidor. A sincronização do dispositivo copia reservas confirmadas para este telefone. SMS, WhatsApp e notificações push são controlados nas Configurações.

            5. Planos: cartões usam Stripe. PIX no Brasil é pagamento único com renovação manual. Automático e Auto-Agenda exigem plano pago ativo.

            As chamadas recentes mostram dados, resumos, transcrições e gravações quando disponíveis. Abra uma chamada para reproduzir a gravação ou alterar o status.
            """.trimIndent(),
            """
            1. Elige el modo: Atiendo yo envía las llamadas a tu teléfono; Automático permite que la IA responda tras el retraso; Auto-Agenda permite reservar según el horario y requiere un plan de pago.

            2. Configura la recepcionista: elige y escucha la voz Gemini, configura saludo, servicios, precios, horario, idiomas y teléfono de transferencia.

            3. Activa el desvío: abre los códigos, elige llamadas sin respuesta o todas las llamadas, marca el código del operador y prueba llamando desde otro teléfono. Desactivar muestra el código de cancelación.

            4. Calendario y notificaciones: conecta Google Calendar para reservas en el servidor. La sincronización del dispositivo copia las reservas confirmadas a este teléfono. SMS, WhatsApp y notificaciones push se controlan en Ajustes.

            5. Planes: las tarjetas usan Stripe. PIX en Brasil es un pago único con renovación manual. Automático y Auto-Agenda requieren un plan de pago activo.

            Las llamadas recientes muestran datos, resúmenes, transcripciones y grabaciones cuando están disponibles. Abre una llamada para reproducirla o cambiar su estado.
            """.trimIndent()
        )
        AlertDialog.Builder(ctx)
            .setTitle(ReceptionistStrings.tr("AI Receptionist — Help", "AI Recepcjonistka — pomoc", "Recepcionista IA — ajuda", "Recepcionista IA — ayuda"))
            .setMessage(message)
            .setPositiveButton(ReceptionistStrings.tr("Close", "Zamknij", "Fechar", "Cerrar"), null)
            .show()
    }

    private fun showForwardingDialog() {
        val ctx = context ?: return
        scope?.launch {
            try {
                val info = ReceptionistApi.getForwarding(ctx)
                val content = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(24, 8, 24, 0)
                }
                content.addView(TextView(ctx).apply {
                    text = ReceptionistStrings.tr("AI Receptionist number: ", "Numer AI Recepcjonistki: ", "Número da rececionista IA: ", "Número de la recepcionista IA: ", "KI-Rezeption: ", "Numéro de la réceptionniste IA : ", "AI-receptionistnummer: ", "Numero receptionist IA: ", "Номер ИИ-администратора: ", "Yapay zekâ resepsiyonist numarası: ", "AI受付番号：", "AI 接待员号码：", "AI 接待員號碼：", "Номер AI-адміністратора: ") + "${info.forwardingNumber}\n\n" +
                        "Gdy nie odbierasz: ${info.codeWhenNoAnswer}\n" +
                        "Wszystkie połączenia: ${info.codeAlways}\n" +
                        "Wyłączenie: ${info.disableCode}\n\n" +
                        "Po ustawieniu kodu zadzwoń z innego telefonu na swój numer firmowy. Następnie sprawdź, czy połączenie dotarło do AI."
                    textSize = 14f
                    setTextColor(Color.parseColor("#1F2937"))
                })
                val verifyButton = Button(ctx).apply {
                    text = ReceptionistStrings.tr("Verify forwarding", "Sprawdź przekierowanie", "Verificar o reencaminhamento", "Verificar el desvío", "Weiterleitung prüfen", "Vérifier le renvoi", "Doorschakeling controleren", "Verifica inoltro", "Проверить переадресацию", "Yönlendirmeyi doğrula", "転送を確認", "检查呼叫转接", "檢查通話轉接", "Перевірити переадресацію")
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#2563EB"))
                        cornerRadius = 12f
                    }
                }
                content.addView(verifyButton)
                val disableButton = Button(ctx).apply {
                    text = ReceptionistStrings.tr("Turn off forwarding", "Wyłącz przekierowanie", "Desativar o reencaminhamento", "Desactivar el desvío", "Weiterleitung deaktivieren", "Désactiver le renvoi", "Doorschakeling uitschakelen", "Disattiva inoltro", "Отключить переадресацию", "Yönlendirmeyi kapat", "転送をオフにする", "关闭呼叫转接", "關閉通話轉接", "Вимкнути переадресацію")
                    isAllCaps = false
                    setTextColor(Color.parseColor("#1D4ED8"))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#EFF6FF"))
                        cornerRadius = 12f
                    }
                }
                content.addView(disableButton)
                disableButton.setOnClickListener {
                    val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ServiceApp forwarding", info.disableCode))
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(info.disableCode)}")))
                }
                val dialog = AlertDialog.Builder(ctx)
                    .setTitle("Przekierowanie połączeń Twilio")
                    .setView(content)
                    .setPositiveButton("Ustaw przekierowanie, gdy nie odbierasz") { _, _ ->
                        val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ServiceApp forwarding", info.codeWhenNoAnswer))
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(info.codeWhenNoAnswer)}")))
                    }
                    .setNeutralButton("Przekieruj wszystkie połączenia") { _, _ ->
                        val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ServiceApp forwarding", info.codeAlways))
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(info.codeAlways)}")))
                    }
                    .setNegativeButton("Zamknij", null)
                    .create()
                verifyButton.setOnClickListener {
                    verifyButton.isEnabled = false
                    verifyButton.text = ReceptionistStrings.tr("Checking the call…", "Sprawdzam połączenie…", "A verificar a chamada…", "Comprobando la llamada…", "Anruf wird geprüft…", "Vérification de l’appel…", "Gesprek controleren…", "Verifica della chiamata…", "Проверка звонка…", "Arama kontrol ediliyor…", "通話を確認中…", "正在检查来电…", "正在檢查來電…", "Перевіряємо дзвінок…")
                    scope?.launch {
                        try {
                            val since = System.currentTimeMillis() - 15 * 60 * 1000L
                            var verified = false
                            for (attempt in 0 until 36) {
                                verified = ReceptionistApi.verifyForwarding(ctx, since)
                                if (verified) break
                                kotlinx.coroutines.delay(5000L)
                            }
                            if (verified) {
                                verifyButton.text = ReceptionistStrings.tr("Forwarding active", "Przekierowanie aktywne", "Reencaminhamento ativo", "Desvío activo", "Weiterleitung aktiv", "Renvoi actif", "Doorschakeling actief", "Inoltro attivo", "Переадресация активна", "Yönlendirme etkin", "転送は有効です", "呼叫转接已启用", "通話轉接已啟用", "Переадресацію активовано")
                                Toast.makeText(ctx, ReceptionistStrings.tr("The test call reached the AI Receptionist.", "Połączenie testowe dotarło do AI Recepcjonistki.", "A chamada de teste chegou à rececionista IA.", "La llamada de prueba llegó a la recepcionista IA.", "Der Testanruf hat die KI-Rezeption erreicht.", "L’appel de test est arrivé à la réceptionniste IA.", "De testoproep heeft de AI-receptionist bereikt.", "La chiamata di prova ha raggiunto la receptionist IA.", "Тестовый звонок поступил ИИ-администратору.", "Test araması yapay zekâ resepsiyonistine ulaştı.", "テスト通話がAI受付に届きました。", "测试来电已接通 AI 接待员。", "測試來電已接通 AI 接待員。", "Тестовий дзвінок надійшов до AI-адміністратора."), Toast.LENGTH_LONG).show()
                            } else {
                                verifyButton.text = ReceptionistStrings.tr("No call detected — try again", "Nie wykryto połączenia — spróbuj ponownie", "Não foi detetada nenhuma chamada — tente novamente", "No se detectó ninguna llamada; inténtalo de nuevo", "Kein Anruf erkannt – bitte erneut versuchen", "Aucun appel détecté — réessayez", "Geen gesprek gedetecteerd — probeer opnieuw", "Nessuna chiamata rilevata — riprova", "Звонок не обнаружен — попробуйте снова", "Arama algılanmadı — tekrar deneyin", "通話が検出されません。もう一度お試しください", "未检测到来电，请重试", "未偵測到來電，請重試", "Не виявлено дзвінка — спробуйте ще раз")
                                Toast.makeText(ctx, ReceptionistStrings.tr("No forwarded call detected yet. Check the carrier code and call again from another phone.", "Nie wykryto jeszcze połączenia. Sprawdź kod operatora i zadzwoń ponownie z innego telefonu.", "Ainda não foi detetada uma chamada reencaminhada. Verifique o código da operadora e ligue novamente de outro telefone.", "Aún no se ha detectado una llamada desviada. Comprueba el código del operador y vuelve a llamar desde otro teléfono.", "Noch kein weitergeleiteter Anruf erkannt. Prüfen Sie den Netzcode und rufen Sie erneut von einem anderen Telefon an.", "Aucun appel transféré détecté. Vérifiez le code opérateur et appelez à nouveau depuis un autre téléphone.", "Nog geen doorgeschakeld gesprek gedetecteerd. Controleer de provider-code en bel opnieuw vanaf een andere telefoon.", "Nessuna chiamata inoltrata rilevata. Controlla il codice dell’operatore e richiama da un altro telefono.", "Переадресованный звонок пока не обнаружен. Проверьте код оператора и позвоните снова с другого телефона.", "Henüz yönlendirilmiş arama algılanmadı. Operatör kodunu kontrol edin ve başka bir telefondan tekrar arayın.", "転送された通話がまだ検出されません。通信事業者コードを確認し、別の電話から再度おかけください。", "尚未检测到转接来电。请检查运营商代码，并使用另一部手机再次拨打。", "尚未偵測到轉接來電。請檢查電信業者代碼，並使用另一支手機再次撥打。", "Переадресований дзвінок ще не виявлено. Перевірте код оператора та зателефонуйте ще раз з іншого телефона。"), Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            verifyButton.text = ReceptionistStrings.tr("Verify forwarding", "Sprawdź przekierowanie", "Verificar o reencaminhamento", "Verificar el desvío", "Weiterleitung prüfen", "Vérifier le renvoi", "Doorschakeling controleren", "Verifica inoltro", "Проверить переадресацию", "Yönlendirmeyi doğrula", "転送を確認", "检查呼叫转接", "檢查通話轉接", "Перевірити переадресацію")
                            Toast.makeText(ctx, ReceptionistStrings.tr("Verification failed: ", "Weryfikacja nie powiodła się: ", "A verificação falhou: ", "La verificación falló: ", "Überprüfung fehlgeschlagen: ", "Échec de la vérification : ", "Controle mislukt: ", "Verifica non riuscita: ", "Проверка не удалась: ", "Doğrulama başarısız: ", "確認に失敗しました：", "验证失败：", "驗證失敗：", "Перевірка не вдалася: ") + (e.message ?: ""), Toast.LENGTH_LONG).show()
                        } finally {
                            verifyButton.isEnabled = true
                        }
                    }
                }
                dialog.show()
            } catch (e: Exception) {
                Toast.makeText(ctx, ReceptionistStrings.tr("Could not load forwarding codes: ", "Nie udało się pobrać kodów przekierowania: ", "Não foi possível carregar os códigos de reencaminhamento: ", "No se pudieron cargar los códigos de desvío: ", "Weiterleitungscodes konnten nicht geladen werden: ", "Impossible de charger les codes de renvoi : ", "Doorschakelcodes konden niet worden geladen: ", "Impossibile caricare i codici di inoltro: ", "Не удалось загрузить коды переадресации: ", "Yönlendirme kodları yüklenemedi: ", "転送コードを読み込めませんでした：", "无法加载呼叫转接代码：", "無法載入通話轉接代碼：", "Не вдалося завантажити коди переадресації: ") + (e.message ?: ""), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showPixPaymentForm(plan: ReceptionistApi.Plan) {
        val ctx = context ?: return
        val form = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        fun field(hint: String, inputType: Int): EditText =
            EditText(ctx).apply {
                this.hint = hint
                this.inputType = inputType
                maxLines = 1
                setPadding(12, 12, 12, 12)
            }
        val name = field("Payer full name", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val email = field("Payer email", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val taxId = field("CPF", android.text.InputType.TYPE_CLASS_NUMBER)
        form.addView(name)
        form.addView(email)
        form.addView(taxId)
        val dialog = AlertDialog.Builder(ctx)
            .setTitle("Brazil PIX payment")
            .setMessage("Enter the payer details to create a one-time PIX QR code.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create PIX", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val payerName = name.text.toString().trim()
                val payerEmail = email.text.toString().trim()
                val normalizedTaxId = ReceptionistApi.normalizeBrazilianTaxId(taxId.text.toString())
                if (payerName.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(payerEmail).matches() || normalizedTaxId == null) {
                    Toast.makeText(ctx, "Enter a name, valid email and valid CPF/CNPJ.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (creatingReceptionistPix) return@setOnClickListener
                creatingReceptionistPix = true
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                dialog.dismiss()
                scope?.launch {
                    try {
                        val session = ReceptionistApi.createReceptionistPix(ctx, plan, payerName, payerEmail, normalizedTaxId)
                        val paymentStatus = session.status.lowercase()
                        if (paymentStatus == "paid" || paymentStatus == "succeeded") {
                            val verified = ReceptionistApi.verifyReceptionistPayment(ctx, session.paymentIntentId, null, plan)
                            if (verified.status.equals("active", true) || verified.status.equals("paid", true) || verified.status.equals("succeeded", true)) {
                                Toast.makeText(ctx, "Płatność PIX potwierdzona — pakiet aktywny.", Toast.LENGTH_LONG).show()
                                loadRealData()
                            } else {
                                Toast.makeText(ctx, "Płatność PIX oczekuje na potwierdzenie.", Toast.LENGTH_LONG).show()
                            }
                        } else if (session.pixCode.isBlank()) {
                            throw IllegalStateException("Serwer nie zwrócił kodu PIX QR.")
                        } else {
                            showPixPaymentSession(plan, session)
                        }
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "PIX payment failed: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        creatingReceptionistPix = false
                    }
                } ?: run { creatingReceptionistPix = false }
            }
        }
        dialog.show()
    }

    private fun showPixPaymentSession(plan: ReceptionistApi.Plan, session: ReceptionistApi.PixSession) {
        val ctx = context ?: return
        receptionistPixHandler.removeCallbacks(receptionistPixPoll)
        receptionistPixDialog?.dismiss()
        receptionistPixDialog = null
        receptionistPixPlan = plan
        receptionistPixSession = session
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 12, 24, 12)
        }
        val qr = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                (240 * resources.displayMetrics.density).toInt(),
                (240 * resources.displayMetrics.density).toInt()
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        content.addView(qr)
        val remoteQr = session.qrImageUrl?.takeIf { it.startsWith("https://") }
        if (remoteQr != null) {
            com.bumptech.glide.Glide.with(this).load(remoteQr).into(qr)
        } else {
            try {
                val matrix = QRCodeWriter().encode(session.pixCode, BarcodeFormat.QR_CODE, 420, 420)
                val bitmap = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888)
                for (x in 0 until 420) for (y in 0 until 420) {
                    bitmap.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
                qr.setImageBitmap(bitmap)
            } catch (e: Exception) {
                Toast.makeText(ctx, "Could not generate PIX QR code: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
        val code = TextView(ctx).apply {
            text = session.pixCode
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, 12, 0, 12)
        }
        content.addView(code)
        val dialog = AlertDialog.Builder(ctx)
            .setTitle("PIX — ${plan.name}")
            .setMessage("Scan the QR code or copy the PIX code. Payment status is checked automatically.")
            .setView(ScrollView(ctx).apply { addView(content) })
            .setNegativeButton("Close", null)
            .setPositiveButton("Copy PIX code", null)
            .setNeutralButton("Check payment", null)
            .create()
        receptionistPixDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("ServiceApp PIX", session.pixCode))
                Toast.makeText(ctx, "PIX code copied", Toast.LENGTH_SHORT).show()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                verifyReceptionistPix(true)
            }
        }
        dialog.setOnDismissListener {
            receptionistPixHandler.removeCallbacks(receptionistPixPoll)
            receptionistPixDialog = null
        }
        dialog.show()
        receptionistPixHandler.postDelayed(receptionistPixPoll, 5000L)
    }

    private fun showPixQrPlansDialog() {
        val ctx = context ?: return
        scope?.launch {
            try {
                val plans = ReceptionistApi.listPlans(ctx).sortedBy { it.minutes }
                if (plans.isEmpty()) {
                    Toast.makeText(ctx, "Brak dostępnych pakietów PIX dla tego kraju.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                var selected = 0
                val labels = plans.map { "${it.name} — ${it.minutes} min" }.toTypedArray()
                AlertDialog.Builder(ctx)
                    .setTitle("Wybierz pakiet do płatności PIX")
                    .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
                    .setPositiveButton("Kontynuuj") { _, _ ->
                        plans.getOrNull(selected)?.let { showPixPaymentForm(it) }
                    }
                    .setNegativeButton("Anuluj", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "Nie udało się pobrać pakietów: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showPlansDialog() {
        val ctx = context ?: return
        scope?.launch {
            try {
                val plans = ReceptionistApi.listPlans(ctx).sortedBy { it.minutes }
                if (plans.isEmpty()) {
                    Toast.makeText(ctx, "No subscription plans available for your country yet.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                // Backend region languages become the default unless user picked their own.
                ReceptionistApi.adoptPlanLanguages(ctx, plans.firstOrNull()?.languages)
                val perMonth = ReceptionistStrings.tr("/month", "/mies.", "/mês", "/mes")
                val labels = plans.map {
                    "${it.name} — ${it.formattedPrice()}$perMonth • ${it.minutes} min"
                }.toTypedArray()
                var selected = plans.indexOfFirst { it.id == activeUsage?.plan }.coerceAtLeast(0)
                val region = plans.firstOrNull()?.region
                    ?: ReceptionistApi.regionForCountry(ReceptionistApi.deviceCountry())
                val isBrazil = ReceptionistApi.deviceCountry().equals("BR", ignoreCase = true)
                val header = buildString {
                    activeUsage?.let { u ->
                        append("Current: ${u.plan ?: "free"} (${u.minutesLeft} min left)")
                        if (u.cancelAtPeriodEnd) append(" — cancels at period end")
                        append("\n")
                    }
                    append("Country: ${ReceptionistApi.deviceCountry()} • Region: $region")
                    if (isBrazil) {
                        append("\n" + ReceptionistStrings.tr(
                            "Card: recurring monthly subscription. PIX: one-time payment for one month; renew manually.",
                            "Karta: miesięczna subskrypcja odnawiana automatycznie. PIX: jednorazowa płatność za miesiąc; odnowienie ręczne.",
                            "Cartão: assinatura mensal recorrente. PIX: pagamento único por um mês; renovação manual.",
                            "Tarjeta: suscripción mensual recurrente. PIX: pago único por un mes; renovación manual."
                        ))
                    }
                    append("\nLanguages: ${ReceptionistApi.getAcceptedLanguages(ctx)}")
                }
                val canCancel = activeUsage?.let { usage ->
                    !usage.plan.isNullOrBlank() && usage.plan != "free" && !usage.cancelAtPeriodEnd
                } == true
                val builder = AlertDialog.Builder(ctx)
                    .setTitle(ReceptionistStrings.tr(
                        "AI Receptionist — monthly subscription",
                        "AI Recepcjonistka — subskrypcja miesięczna",
                        "Recepcionista IA — assinatura mensal",
                        "Recepcionista IA — suscripción mensual"))
                    .setMessage(header)
                    .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
                    .setPositiveButton(if (isBrazil) "Pay with card" else "Pay with Stripe") { _, _ ->
                        val plan = plans.getOrNull(selected) ?: return@setPositiveButton
                        startNativeCardCheckout(plan)
                    }

                if (isBrazil) {
                    // The current EU WebService supports one-time PIX payments,
                    // not recurring Pix Automático mandates. Route users through the
                    // supported PIX QR flow instead of a nonexistent backend endpoint.
                    builder.setNegativeButton("Pay with PIX") { _, _ ->
                        showPixQrPlansDialog()
                    }
                    if (canCancel) {
                        builder.setNeutralButton(ReceptionistStrings.tr(
                            "Cancel subscription", "Anuluj subskrypcję",
                            "Cancelar assinatura", "Cancelar suscripción")) { _, _ ->
                            confirmCancelSubscription()
                        }
                    } else {
                        builder.setNeutralButton(ReceptionistStrings.tr(
                            "Close", "Zamknij", "Fechar", "Cerrar"), null)
                    }
                } else if (canCancel) {
                    builder.setNegativeButton(ReceptionistStrings.tr(
                        "Cancel subscription", "Anuluj subskrypcję",
                        "Cancelar assinatura", "Cancelar suscripción")) { _, _ ->
                        confirmCancelSubscription()
                    }
                    builder.setNeutralButton(ReceptionistStrings.tr(
                        "Close", "Zamknij", "Fechar", "Cerrar"), null)
                } else {
                    builder.setNegativeButton(ReceptionistStrings.tr(
                        "Close", "Zamknij", "Fechar", "Cerrar"), null)
                }
                builder.show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "Błąd pobierania planów: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Native Stripe PaymentSheet subscription, matching iOS (no browser checkout). */
    private fun startNativeCardCheckout(plan: ReceptionistApi.Plan) {
        val ctx = context ?: return
        if (nativeSubscriptionCheckoutInProgress) return
        nativeSubscriptionCheckoutInProgress = true
        scope?.launch {
            try {
                val subscription = ReceptionistApi.createNativeSubscription(ctx, plan)
                val status = subscription.status.orEmpty()
                if (status.equals("active", true) || status.equals("trialing", true)) {
                    val verified = ReceptionistApi.verifyReceptionistPayment(ctx, null, subscription.subscriptionId, plan)
                    nativeSubscriptionCheckoutInProgress = false
                    if (verified.status.equals("active", true) || verified.status.equals("paid", true) || verified.status.equals("succeeded", true)) {
                        Toast.makeText(ctx, "Subskrypcja aktywowana.", Toast.LENGTH_LONG).show()
                        loadRealData()
                    } else {
                        Toast.makeText(ctx, "Status subskrypcji: ${verified.status}", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                val secret = subscription.paymentIntentClientSecret
                    ?: throw IllegalStateException("Stripe did not return a PaymentIntent client secret.")
                PaymentConfiguration.init(ctx, BuildConfig.STRIPE_PUBLISHABLE_KEY)
                pendingSubscriptionPlan = plan
                pendingNativeSubscription = subscription
                val configuration = PaymentSheet.Configuration.Builder("ServiceApp").apply {
                    if (subscription.customerId.isNotBlank() && !subscription.ephemeralKeySecret.isNullOrBlank()) {
                        customer(PaymentSheet.CustomerConfiguration(subscription.customerId, subscription.ephemeralKeySecret))
                    }
                }.build()
                receptionistPaymentSheet?.presentWithPaymentIntent(secret, configuration)
                    ?: throw IllegalStateException("Stripe PaymentSheet is not ready.")
            } catch (e: Exception) {
                nativeSubscriptionCheckoutInProgress = false
                Toast.makeText(ctx, "Stripe checkout failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } ?: run { nativeSubscriptionCheckoutInProgress = false }
    }

    private fun onNativePaymentSheetResult(result: PaymentSheetResult) {
        val ctx = context ?: return
        val plan = pendingSubscriptionPlan ?: return
        val subscription = pendingNativeSubscription ?: return
        when (result) {
            is PaymentSheetResult.Completed -> {
                paymentScope.launch {
                    try {
                        val verified = ReceptionistApi.verifyReceptionistPayment(ctx, null, subscription.subscriptionId, plan)
                        if (verified.status.equals("active", true) || verified.status.equals("paid", true) || verified.status.equals("succeeded", true)) {
                            Toast.makeText(ctx, "Płatność potwierdzona — pakiet aktywny.", Toast.LENGTH_LONG).show()
                            pendingSubscriptionPlan = null
                            pendingNativeSubscription = null
                            loadRealData()
                        } else {
                            Toast.makeText(ctx, "Płatność oczekuje na potwierdzenie: ${verified.status}", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Nie udało się potwierdzić płatności: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        nativeSubscriptionCheckoutInProgress = false
                    }
                }
            }
            is PaymentSheetResult.Canceled -> {
                nativeSubscriptionCheckoutInProgress = false
                pendingSubscriptionPlan = null
                pendingNativeSubscription = null
                Toast.makeText(ctx, "Płatność anulowana.", Toast.LENGTH_LONG).show()
            }
            is PaymentSheetResult.Failed -> {
                nativeSubscriptionCheckoutInProgress = false
                pendingSubscriptionPlan = null
                pendingNativeSubscription = null
                Toast.makeText(ctx, "Płatność nie powiodła się: ${result.error.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun verifyReceptionistPix(showMessage: Boolean) {
        val ctx = context ?: return
        val plan = receptionistPixPlan ?: return
        val session = receptionistPixSession ?: return
        val activeScope = scope ?: return
        if (verifyingReceptionistPix) return
        verifyingReceptionistPix = true
        verifyingReceptionistPixIntentId = session.paymentIntentId
        activeScope.launch {
            try {
                val result = ReceptionistApi.verifyReceptionistPayment(ctx, session.paymentIntentId, null, plan)
                // Ignore a late response if the user has replaced this PIX checkout.
                if (receptionistPixSession !== session || receptionistPixPlan?.id != plan.id) return@launch
                if (result.status.equals("active", true) || result.status.equals("paid", true) || result.status.equals("succeeded", true)) {
                    receptionistPixHandler.removeCallbacks(receptionistPixPoll)
                    receptionistPixDialog?.dismiss()
                    receptionistPixPlan = null
                    receptionistPixSession = null
                    Toast.makeText(ctx, "Payment confirmed — plan activated.", Toast.LENGTH_LONG).show()
                    loadRealData()
                } else if (showMessage) {
                    Toast.makeText(ctx, "Payment status: ${result.status}. Try again after payment.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                if (showMessage) Toast.makeText(ctx, "Could not verify PIX payment: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                if (verifyingReceptionistPixIntentId == session.paymentIntentId) {
                    verifyingReceptionistPix = false
                    verifyingReceptionistPixIntentId = null
                }
            }
        }
    }

    private fun confirmCancelSubscription() {
        val ctx = context ?: return
        AlertDialog.Builder(ctx)
            .setTitle(ReceptionistStrings.tr(
                "Cancel subscription?", "Anulować subskrypcję?",
                "Cancelar a assinatura?", "¿Cancelar la suscripción?"))
            .setMessage(ReceptionistStrings.tr(
                "Auto-renewal stops; access continues until the end of the paid period.",
                "Automatyczne odnawianie zostanie wyłączone; dostęp działa do końca opłaconego okresu.",
                "A renovação automática para; o acesso continua até o fim do período pago.",
                "La renovación automática se detiene; el acceso continúa hasta el fin del período pagado."))
            .setPositiveButton(ReceptionistStrings.tr(
                "Cancel subscription", "Anuluj subskrypcję",
                "Cancelar assinatura", "Cancelar suscripción")) { _, _ ->
                scope?.launch {
                    try {
                        ReceptionistApi.cancelSubscription(ctx)
                        Toast.makeText(ctx, ReceptionistStrings.tr(
                            "Subscription will cancel at period end",
                            "Subskrypcja anulowana na koniec okresu",
                            "A assinatura será cancelada no fim do período",
                            "La suscripción se cancelará al fin del período"),
                            Toast.LENGTH_LONG).show()
                        loadRealData()
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Cancel failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(ReceptionistStrings.tr(
                "Keep subscription", "Zostaw subskrypcję",
                "Manter assinatura", "Mantener suscripción"), null)
            .show()
    }

    // ---- Languages & demo recordings ----

    private fun demoScenarioTitles(lang: String): List<String> = when (lang) {
        "pt" -> listOf("Encanador", "Eletricista", "Ar-condicionado")
        "es" -> listOf("Fontanero", "Electricista", "Aire acondicionado")
        "fr" -> listOf("Plombier", "Électricien", "Climatisation")
        "pl" -> listOf("Hydraulik", "Elektryk", "Klimatyzacja")
        "de" -> listOf("Klempner", "Elektriker", "Klimaanlage")
        "it" -> listOf("Idraulico", "Elettricista", "Condizionatore")
        "nl" -> listOf("Loodgieter", "Elektricien", "Airconditioning")
        else -> listOf("Plumber", "Electrician", "Air conditioning")
    }

    private fun makeLanguagesDemoCard(): LinearLayout {
        val ctx = requireContext()
        val card = makeCard()
        val accepted = ReceptionistApi.getAcceptedLanguageCodes(ctx)
        val primary = ReceptionistApi.primaryLanguage(ctx)

        // Paid/live: language choice stays, demo recordings/transcripts go.
        val demoPurged = ReceptionistApi.isDemoPurged(ctx)
        card.addView(makeLabel(if (demoPurged) ReceptionistStrings.tr(
            "Receptionist languages",
            "Języki recepcjonistki",
            "Idiomas da recepcionista",
            "Idiomas de la recepcionista") else ReceptionistStrings.tr(
            "Receptionist languages & demo calls",
            "Języki recepcjonistki i rozmowy demo",
            "Idiomas da recepcionista e chamadas demo",
            "Idiomas de la recepcionista y llamadas demo"), 16f, true, "#111827"))
        card.addView(makeLabel(if (demoPurged) ReceptionistStrings.tr(
            "Tap a language to enable it and make it primary. Tap again to disable.",
            "Dotknij języka, aby go włączyć i ustawić jako główny. Dotknij ponownie, aby wyłączyć.",
            "Toque em um idioma para ativá-lo e torná-lo principal. Toque de novo para desativar.",
            "Toca un idioma para activarlo y hacerlo principal. Tócalo de nuevo para desactivarlo.") else ReceptionistStrings.tr(
            "Tap a language to enable it and make it primary (voice + demo). Tap again to disable.",
            "Dotknij języka, aby go włączyć i ustawić jako główny (głos + demo). Dotknij ponownie, aby wyłączyć.",
            "Toque em um idioma para ativá-lo e torná-lo principal (voz + demo). Toque de novo para desativar.",
            "Toca un idioma para activarlo y hacerlo principal (voz + demo). Tócalo de nuevo para desactivarlo."),
            12f, false, "#6B7280").apply { setPadding(0, dp(4), 0, dp(8)) })

        ReceptionistApi.supportedLanguages.chunked(4).forEach { rowOptions ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            rowOptions.forEach { option ->
                val selected = option.code in accepted
                val label = if (option.code == primary) "● ${option.label}" else option.label
                val btn = makeChipButton(label, selected) { toggleLanguage(option.code) }
                    .apply { setPadding(dp(2), 0, dp(2), 0) }
                row.addView(btn, LinearLayout.LayoutParams(0, dp(38), 1f)
                    .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            card.addView(row)
        }

        if (demoPurged) return card

        card.addView(spacer(8))
        card.addView(makeLabel(ReceptionistStrings.tr(
            "Demo recordings", "Nagrania demo", "Gravações demo", "Grabaciones demo"),
            14f, true, "#111827"))
        val titles = demoScenarioTitles(primary)
        val demoRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        titles.forEachIndexed { scenario, title ->
            val playing = demoPlayingScenario == scenario
            val btn = makeChipButton("${if (playing) "■" else "▶"} $title", playing) {
                playDemo(scenario)
            }.apply { setPadding(dp(2), 0, dp(2), 0) }
            demoRow.addView(btn, LinearLayout.LayoutParams(0, dp(42), 1f)
                .apply { setMargins(dp(3), dp(6), dp(3), dp(3)) })
        }
        card.addView(demoRow)

        if (primary in listOf("pl", "de", "it", "nl")) {
            // Recordings for these languages are created separately; playback
            // starts working as soon as the mp3 files are uploaded to hosting.
            card.addView(makeLabel(when (primary) {
                "pl" -> "Nagrania demo w tym języku będą dostępne po wgraniu plików na serwer."
                "de" -> "Demo-Aufnahmen in dieser Sprache sind verfügbar, sobald die Dateien hochgeladen sind."
                "it" -> "Le registrazioni demo in questa lingua saranno disponibili dopo il caricamento dei file."
                else -> "Demo-opnames in deze taal zijn beschikbaar zodra de bestanden zijn geüpload."
            }, 12f, false, "#1D4ED8").apply { setPadding(0, dp(4), 0, 0) })
        }

        val lines = demoTranscripts[primary]?.get(demoScenario).orEmpty()
        if (lines.isNotEmpty()) {
            card.addView(makeLabel(ReceptionistStrings.tr(
                "Transcript", "Transkrypt", "Transcrição", "Transcripción"),
                13f, true, "#111827").apply { setPadding(0, dp(10), 0, dp(4)) })
            lines.forEach { (isAi, text) ->
                card.addView(makeLabel(
                    "${if (isAi) "Sofia" else "Client"}: $text",
                    12f, false, if (isAi) "#1D4ED8" else "#374151"
                ).apply { setPadding(0, dp(2), 0, dp(2)) })
            }
        }
        return card
    }

    private fun toggleLanguage(code: String) {
        val ctx = context ?: return
        val current = ReceptionistApi.getAcceptedLanguageCodes(ctx).toMutableList()
        if (code in current) {
            if (current.size == 1) {
                Toast.makeText(ctx, ReceptionistStrings.tr(
                    "Keep at least one language", "Zostaw co najmniej jeden język",
                    "Mantenha pelo menos um idioma", "Mantén al menos un idioma"),
                    Toast.LENGTH_SHORT).show()
                return
            }
            current.remove(code)
        } else {
            // Newly enabled language becomes primary (voice + demo).
            current.add(0, code)
        }
        stopDemo()
        ReceptionistApi.setAcceptedLanguages(ctx, current.joinToString(","))
        rebuild()
        if (ReceptionistApi.isLinked(ctx)) {
            scope?.launch {
                try {
                    ReceptionistApi.saveConfig(ctx, ReceptionistApi.buildConfigFromPrefs(ctx))
                } catch (_: Exception) {
                    Toast.makeText(ctx, ReceptionistStrings.syncFailed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun playDemo(scenario: Int) {
        val ctx = context ?: return
        if (demoPlayingScenario == scenario) {
            stopDemo()
            rebuild()
            return
        }
        stopDemo()
        demoScenario = scenario
        val lang = ReceptionistApi.primaryLanguage(ctx)
        // Natural website recordings, streamed: /audio/{lang}-{scenario}.mp3
        val url = "https://receptionist.serviceapp.mobi/audio/$lang-$scenario.mp3"
        try {
            demoPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { it.start() }
                setOnCompletionListener {
                    demoPlayingScenario = null
                    if (isAdded) rebuild()
                }
                setOnErrorListener { _, _, _ ->
                    demoPlayingScenario = null
                    if (isAdded) {
                        Toast.makeText(ctx, ReceptionistStrings.tr(
                            "Demo recording not available yet for this language.",
                            "Nagranie demo w tym języku nie jest jeszcze dostępne.",
                            "A gravação demo neste idioma ainda não está disponível.",
                            "La grabación demo en este idioma aún no está disponible."),
                            Toast.LENGTH_LONG).show()
                        rebuild()
                    }
                    true
                }
                prepareAsync()
            }
            demoPlayingScenario = scenario
        } catch (e: Exception) {
            demoPlayingScenario = null
            Toast.makeText(ctx, "Demo: ${e.message}", Toast.LENGTH_LONG).show()
        }
        rebuild()
    }

    private fun stopDemo() {
        try { demoPlayer?.stop() } catch (_: Exception) {}
        try { demoPlayer?.release() } catch (_: Exception) {}
        demoPlayer = null
        demoPlayingScenario = null
    }

    // Demo transcripts matching https://receptionist.serviceapp.mobi/audio/{lang}-{scenario}.mp3
    // (0 = plumber, 1 = electrician, 2 = air conditioning). en/es/pt/fr mirror the
    // website/iOS recordings; pl/de/it/nl are ready for their recordings once uploaded.
    private val demoTranscripts: Map<String, Map<Int, List<Pair<Boolean, String>>>> = mapOf(
        "pt" to mapOf(
            0 to listOf(false to "Olá, meu cano estourou! Água por todo lado!", true to "Olá, aqui é a Recepcionista de serviços de encanamento. Como posso ajudar?", false to "Preciso de um encanador urgente. Alguém pode vir amanhã de manhã?", true to "Claro. Tenho amanhã às 9h. Qual é o seu endereço?", false to "Sim, 9h funciona. É Maple Street, 12.", true to "Perfeito, agendei no calendário e estou enviando agora a confirmação por SMS / WhatsApp. Até amanhã!", false to "Muito obrigada! Até amanhã!"),
            1 to listOf(false to "Olá, metade da minha cozinha está sem energia. As luzes estão piscando.", true to "Olá, aqui é a Recepcionista de serviços elétricos. Como posso ajudar?", false to "Preciso de um eletricista hoje, à tarde se possível.", true to "Tenho hoje às 16h30. Qual é o seu endereço e telefone?", false to "Sim, 16h30 é perfeito. É Oak Avenue, 8.", true to "Perfeito, agendei no calendário e estou enviando agora a confirmação por SMS / WhatsApp. Até hoje!", false to "Ótimo, obrigada! Até às 16h30."),
            2 to listOf(false to "Olá, nosso ar-condicionado parou de gelar. Está muito quente aqui dentro.", true to "Olá, aqui é a Recepcionista de serviços de climatização. Como posso ajudar?", false to "Alguém pode verificar amanhã de manhã?", true to "Sim, tenho amanhã às 11h. Qual é o seu endereço?", false to "Sim, 11h funciona para mim. É Pine Road, 45.", true to "Perfeito, agendei no calendário e estou enviando agora a confirmação por SMS / WhatsApp. Até amanhã!", false to "Obrigada! Até amanhã!"),
        ),
        "es" to mapOf(
            0 to listOf(false to "Hola, ¡se me reventó una tubería! Hay agua por todos lados.", true to "Hola, soy Recepcionista de servicios de fontanería. ¿Cómo puedo ayudarte?", false to "Necesito un fontanero urgente. ¿Puede venir alguien mañana por la mañana?", true to "Claro. Tengo mañana a las 9:00. ¿Cuál es tu dirección?", false to "Sí, las 9:00 me viene bien. Es Maple Street 12.", true to "Perfecto, lo he reservado en el calendario y te envío ahora mismo la confirmación por SMS / WhatsApp. ¡Nos vemos mañana!", false to "¡Muchas gracias! ¡Nos vemos mañana!"),
            1 to listOf(false to "Hola, la mitad de mi cocina no tiene luz. Las luces parpadean.", true to "Hola, soy Recepcionista de servicios eléctricos. ¿Cómo puedo ayudarte?", false to "Necesito un electricista hoy, por la tarde si es posible.", true to "Tengo hoy a las 4:30. ¿Cuál es tu dirección y teléfono?", false to "Sí, las 4:30 es perfecto. Es Oak Avenue 8.", true to "Perfecto, lo he reservado en el calendario y te envío ahora mismo la confirmación por SMS / WhatsApp. ¡Nos vemos hoy!", false to "¡Genial, gracias! Nos vemos a las 4:30."),
            2 to listOf(false to "Hola, nuestro aire acondicionado dejó de enfriar. Hace mucho calor dentro.", true to "Hola, soy Recepcionista de servicios de climatización. ¿Cómo puedo ayudarte?", false to "¿Puede alguien revisarlo mañana por la mañana?", true to "Sí, tengo mañana a las 11:00. ¿Cuál es tu dirección?", false to "Sí, las 11:00 me viene bien. Es Pine Road 45.", true to "Perfecto, lo he reservado en el calendario y te envío ahora mismo la confirmación por SMS / WhatsApp. ¡Nos vemos mañana!", false to "¡Gracias! ¡Nos vemos mañana!"),
        ),
        "en" to mapOf(
            0 to listOf(false to "Hi, my pipe burst! Water is everywhere.", true to "Hello, this is Receptionist for plumbing services. How can I help you?", false to "I need a plumber urgently. Can someone come tomorrow morning?", true to "Of course. I have tomorrow at 9:00. What is your address?", false to "Yes, 9:00 works. It’s 12 Maple Street.", true to "Perfect, I booked it in the calendar and I’m sending you an SMS / WhatsApp confirmation right now. See you tomorrow!", false to "Thank you so much! See you tomorrow."),
            1 to listOf(false to "Hi, half my kitchen has no power. The lights keep flickering.", true to "Hello, this is Receptionist for electrical services. How can I help?", false to "I need an electrician today, in the afternoon if possible.", true to "I have today at 4:30. What is your address and phone number?", false to "Yes, 4:30 is perfect. It’s 8 Oak Avenue.", true to "Perfect, I booked it in the calendar and I’m sending you an SMS / WhatsApp confirmation right now. See you today!", false to "Great, thank you! See you at 4:30."),
            2 to listOf(false to "Hi, our air conditioning stopped cooling. It is so hot inside.", true to "Hello, this is Receptionist for air conditioning services. How can I help?", false to "Can someone check it tomorrow morning?", true to "Yes, I have tomorrow at 11:00. What is your address?", false to "Yes, 11:00 works for me. It’s 45 Pine Road.", true to "Perfect, I booked it in the calendar and I’m sending you an SMS / WhatsApp confirmation right now. See you tomorrow!", false to "Thank you! See you tomorrow."),
        ),
        "fr" to mapOf(
            0 to listOf(false to "Bonjour, mon tuyau a éclaté ! Il y a de l’eau partout !", true to "Bonjour, c’est Réceptionniste pour les services de plomberie. Comment puis-je vous aider ?", false to "J’ai besoin d’un plombier en urgence. Quelqu’un peut venir demain matin ?", true to "Bien sûr. J’ai demain à 9h00. Quelle est votre adresse ?", false to "Oui, 9h00 me convient. C’est au 12, rue Maple.", true to "Parfait, j’ai réservé dans le calendrier et je vous envoie tout de suite la confirmation par SMS / WhatsApp. À demain !", false to "Merci beaucoup ! À demain !"),
            1 to listOf(false to "Bonjour, la moitié de ma cuisine n’a plus de courant. Les lumières clignotent.", true to "Bonjour, c’est Réceptionniste pour les services électriques. Comment puis-je vous aider ?", false to "J’ai besoin d’un électricien aujourd’hui, l’après-midi si possible.", true to "J’ai aujourd’hui à 16h30. Quelle est votre adresse et votre numéro ?", false to "Oui, 16h30 c’est parfait. C’est au 8, avenue Oak.", true to "Parfait, j’ai réservé dans le calendrier et je vous envoie tout de suite la confirmation par SMS / WhatsApp. À tout à l’heure !", false to "Super, merci ! À 16h30."),
            2 to listOf(false to "Bonjour, notre climatisation ne refroidit plus. Il fait très chaud à l’intérieur.", true to "Bonjour, c’est Réceptionniste pour la climatisation. Comment puis-je vous aider ?", false to "Quelqu’un peut vérifier demain matin ?", true to "Oui, j’ai demain à 11h00. Quelle est votre adresse ?", false to "Oui, 11h00 me convient. C’est au 45, rue Pine.", true to "Parfait, j’ai réservé dans le calendrier et je vous envoie tout de suite la confirmation par SMS / WhatsApp. À demain !", false to "Merci ! À demain !"),
        ),
        "pl" to mapOf(
            0 to listOf(false to "Dzień dobry, pękła mi rura! Woda jest wszędzie.", true to "Dzień dobry, tu Recepcjonistka usług hydraulicznych. W czym mogę pomóc?", false to "Pilnie potrzebuję hydraulika. Czy ktoś może przyjechać jutro rano?", true to "Oczywiście. Mam wolny termin jutro o 9:00. Jaki jest Pana adres?", false to "Tak, 9:00 mi pasuje. Maple Street 12.", true to "Świetnie, zapisałam wizytę w kalendarzu i wysyłam potwierdzenie SMS / WhatsApp. Do zobaczenia jutro!", false to "Bardzo dziękuję! Do jutra."),
            1 to listOf(false to "Dzień dobry, w połowie kuchni nie ma prądu. Światła migoczą.", true to "Dzień dobry, tu Recepcjonistka usług elektrycznych. W czym mogę pomóc?", false to "Potrzebuję elektryka dzisiaj, najlepiej po południu.", true to "Mam wolny termin dzisiaj o 16:30. Jaki jest adres i numer telefonu?", false to "Tak, 16:30 jest idealnie. Oak Avenue 8.", true to "Świetnie, zapisałam wizytę w kalendarzu i wysyłam potwierdzenie SMS / WhatsApp. Do zobaczenia dzisiaj!", false to "Super, dziękuję! Do 16:30."),
            2 to listOf(false to "Dzień dobry, nasza klimatyzacja przestała chłodzić. W środku jest bardzo gorąco.", true to "Dzień dobry, tu Recepcjonistka usług klimatyzacyjnych. W czym mogę pomóc?", false to "Czy ktoś może to sprawdzić jutro rano?", true to "Tak, mam wolny termin jutro o 11:00. Jaki jest adres?", false to "Tak, 11:00 mi pasuje. Pine Road 45.", true to "Świetnie, zapisałam wizytę w kalendarzu i wysyłam potwierdzenie SMS / WhatsApp. Do zobaczenia jutro!", false to "Dziękuję! Do jutra."),
        ),
        "de" to mapOf(
            0 to listOf(false to "Hallo, mein Rohr ist geplatzt! Überall ist Wasser.", true to "Hallo, hier ist die Rezeptionistin für Sanitärdienste. Wie kann ich helfen?", false to "Ich brauche dringend einen Klempner. Kann jemand morgen früh kommen?", true to "Natürlich. Ich habe morgen um 9:00 Uhr einen Termin frei. Wie ist Ihre Adresse?", false to "Ja, 9:00 Uhr passt. Maple Street 12.", true to "Perfekt, ich habe den Termin im Kalender eingetragen und sende Ihnen jetzt eine SMS- / WhatsApp-Bestätigung. Bis morgen!", false to "Vielen Dank! Bis morgen."),
            1 to listOf(false to "Hallo, in der Hälfte meiner Küche gibt es keinen Strom. Die Lichter flackern.", true to "Hallo, hier ist die Rezeptionistin für Elektrodienste. Wie kann ich helfen?", false to "Ich brauche heute einen Elektriker, wenn möglich am Nachmittag.", true to "Ich habe heute um 16:30 Uhr einen Termin frei. Wie sind Adresse und Telefonnummer?", false to "Ja, 16:30 Uhr ist perfekt. Oak Avenue 8.", true to "Perfekt, ich habe den Termin im Kalender eingetragen und sende Ihnen jetzt eine SMS- / WhatsApp-Bestätigung. Bis heute!", false to "Super, danke! Bis 16:30 Uhr."),
            2 to listOf(false to "Hallo, unsere Klimaanlage kühlt nicht mehr. Drinnen ist es sehr heiß.", true to "Hallo, hier ist die Rezeptionistin für Klimadienste. Wie kann ich helfen?", false to "Kann das jemand morgen früh prüfen?", true to "Ja, ich habe morgen um 11:00 Uhr einen Termin frei. Wie ist Ihre Adresse?", false to "Ja, 11:00 Uhr passt mir. Pine Road 45.", true to "Perfekt, ich habe den Termin im Kalender eingetragen und sende Ihnen jetzt eine SMS- / WhatsApp-Bestätigung. Bis morgen!", false to "Danke! Bis morgen."),
        ),
        "it" to mapOf(
            0 to listOf(false to "Buongiorno, mi si è rotto un tubo! C'è acqua ovunque.", true to "Buongiorno, sono la Receptionist per i servizi idraulici. Come posso aiutarla?", false to "Mi serve urgentemente un idraulico. Qualcuno può venire domani mattina?", true to "Certo. Ho domani alle 9:00. Qual è il suo indirizzo?", false to "Sì, le 9:00 vanno bene. Maple Street 12.", true to "Perfetto, ho prenotato nel calendario e le invio subito la conferma via SMS / WhatsApp. A domani!", false to "Grazie mille! A domani."),
            1 to listOf(false to "Buongiorno, metà della mia cucina è senza corrente. Le luci tremolano.", true to "Buongiorno, sono la Receptionist per i servizi elettrici. Come posso aiutarla?", false to "Mi serve un elettricista oggi, nel pomeriggio se possibile.", true to "Ho oggi alle 16:30. Quali sono indirizzo e numero di telefono?", false to "Sì, le 16:30 sono perfette. Oak Avenue 8.", true to "Perfetto, ho prenotato nel calendario e le invio subito la conferma via SMS / WhatsApp. A oggi!", false to "Ottimo, grazie! Alle 16:30."),
            2 to listOf(false to "Buongiorno, il nostro condizionatore ha smesso di raffreddare. Dentro fa molto caldo.", true to "Buongiorno, sono la Receptionist per i servizi di climatizzazione. Come posso aiutarla?", false to "Qualcuno può controllarlo domani mattina?", true to "Sì, ho domani alle 11:00. Qual è il suo indirizzo?", false to "Sì, le 11:00 vanno bene per me. Pine Road 45.", true to "Perfetto, ho prenotato nel calendario e le invio subito la conferma via SMS / WhatsApp. A domani!", false to "Grazie! A domani."),
        ),
        "nl" to mapOf(
            0 to listOf(false to "Hallo, mijn leiding is gesprongen! Overal is water.", true to "Hallo, u spreekt met de Receptioniste voor loodgietersdiensten. Hoe kan ik helpen?", false to "Ik heb dringend een loodgieter nodig. Kan er morgenochtend iemand komen?", true to "Natuurlijk. Ik heb morgen om 9:00 uur een plek vrij. Wat is uw adres?", false to "Ja, 9:00 uur komt goed uit. Maple Street 12.", true to "Perfect, ik heb het in de agenda gezet en stuur u nu een sms- / WhatsApp-bevestiging. Tot morgen!", false to "Hartelijk dank! Tot morgen."),
            1 to listOf(false to "Hallo, in de helft van mijn keuken is er geen stroom. De lampen flikkeren.", true to "Hallo, u spreekt met de Receptioniste voor elektrodiensten. Hoe kan ik helpen?", false to "Ik heb vandaag een elektricien nodig, als het kan in de middag.", true to "Ik heb vandaag om 16:30 uur een plek vrij. Wat zijn adres en telefoonnummer?", false to "Ja, 16:30 uur is perfect. Oak Avenue 8.", true to "Perfect, ik heb het in de agenda gezet en stuur u nu een sms- / WhatsApp-bevestiging. Tot vandaag!", false to "Geweldig, bedankt! Tot 16:30 uur."),
            2 to listOf(false to "Hallo, onze airconditioning koelt niet meer. Het is erg warm binnen.", true to "Hallo, u spreekt met de Receptioniste voor klimaatdiensten. Hoe kan ik helpen?", false to "Kan iemand er morgenochtend naar kijken?", true to "Ja, ik heb morgen om 11:00 uur een plek vrij. Wat is uw adres?", false to "Ja, 11:00 uur komt mij goed uit. Pine Road 45.", true to "Perfect, ik heb het in de agenda gezet en stuur u nu een sms- / WhatsApp-bevestiging. Tot morgen!", false to "Bedankt! Tot morgen."),
        ),
    )

    // ---- UI Helpers ----

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun spacer(h: Int): View = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(h))
    }

    private fun makeCard(): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(16)
        setPadding(p, p, p, p)
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.parseColor("#E5E7EB"))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun makeLabel(text: String, sizeSp: Float, bold: Boolean, colorHex: String): TextView =
        TextView(requireContext()).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun makeBadge(text: String, fgHex: String, bgHex: String): TextView =
        TextView(requireContext()).apply {
            this.text = text
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(fgHex))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(20).toFloat()
            }
        }

    private fun makeStatTile(label: String, value: String): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(makeLabel(value, 20f, true, "#111827").apply { gravity = Gravity.CENTER })
        addView(makeLabel(label, 12f, false, "#6B7280").apply { gravity = Gravity.CENTER })
    }

    private fun makeChipButton(label: String, selected: Boolean, onClick: () -> Unit): Button =
        Button(requireContext()).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            setTextColor(if (selected) Color.WHITE else Color.parseColor("#374151"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (selected) "#2563EB" else "#EFF6FF"))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener { onClick() }
        }

    private fun makeActionButton(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): Button =
        Button(requireContext()).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.parseColor(fgHex))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
            setOnClickListener { onClick() }
        }
}

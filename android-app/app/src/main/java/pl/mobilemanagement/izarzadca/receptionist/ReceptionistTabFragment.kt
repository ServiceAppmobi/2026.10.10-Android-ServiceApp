package pl.mobilemanagement.izarzadca.receptionist

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
    private lateinit var rootContainer: LinearLayout
    private var realCalls: List<ReceptionistApi.CallRecord> = emptyList()
    private var realBookings: List<ReceptionistApi.BookingRecord> = emptyList()
    private var activeUsage: ReceptionistApi.Usage? = null
    private var isLoading = true

    override fun getIconResource(): Int = R.drawable.ic_receptionist
    override fun getTitleResource(): Int = R.string.receptionist_tab_title
    override fun getLayout(): Int = R.layout.fragment_receptionist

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
        scope?.cancel()
        scope = null
    }

    private fun loadRealData() {
        val ctx = context ?: return
        isLoading = true
        scope?.launch {
            try {
                ReceptionistApi.provisionTenantIfNeeded(ctx)
                val calls = try { ReceptionistApi.listCalls(ctx) } catch (_: Exception) { emptyList() }
                val bookings = try { ReceptionistApi.listBookings(ctx) } catch (_: Exception) { emptyList() }
                val usage = try { ReceptionistApi.getUsage(ctx) } catch (_: Exception) { null }
                realCalls = calls
                realBookings = bookings
                activeUsage = usage
            } catch (_: Exception) {
                // Offline / backend deploying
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
            val usage = try { ReceptionistApi.getUsage(ctx) } catch (_: Exception) { null }
            activeUsage = usage
            if (usage != null && usage.allowed && usage.plan != null && usage.plan != "free") {
                ReceptionistApi.setMode(ctx, mode)
                rebuild()
                try {
                    ReceptionistApi.saveConfig(ctx, ReceptionistApi.buildConfigFromPrefs(ctx))
                } catch (_: Exception) {
                    Toast.makeText(ctx, ReceptionistStrings.syncFailed, Toast.LENGTH_SHORT).show()
                }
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
        titleRow.addView(makeBadge(statusText, if (mode == "manual") "#B45309" else "#047857", if (mode == "manual") "#FEF3C7" else "#D1FAE5"))
        headerCard.addView(titleRow)

        val fwdNum = ReceptionistApi.getForwardingNumber(ctx) ?: "+19546338254"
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

        // 2. Stats Card
        val statsCard = makeCard()
        val statsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val usageText = activeUsage?.let { "${it.minutesLeft} min" } ?: "15 min"
        statsRow.addView(makeStatTile(ReceptionistStrings.callsLabel, "${realCalls.size}"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsRow.addView(makeStatTile(ReceptionistStrings.bookingsLabel, "${realBookings.size}"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsRow.addView(makeStatTile(ReceptionistStrings.remainingLabel, usageText), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        statsCard.addView(statsRow)
        rootContainer.addView(statsCard)

        // 3. Action Buttons Card
        val actionsCard = makeCard()
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnLiveCall, "#2563EB", "#FFFFFF") {
            startActivity(Intent(ctx, ReceptionistLiveCallActivity::class.java))
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnSettings, "#EFF6FF", "#1D4ED8") {
            startActivity(Intent(ctx, ReceptionistSettingsActivity::class.java))
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnForwarding, "#F3F4F6", "#111827") {
            showForwardingDialog()
        })
        actionsCard.addView(spacer(8))
        actionsCard.addView(makeActionButton(ReceptionistStrings.btnPlans, "#F3F4F6", "#111827") {
            showPlansDialog()
        })
        rootContainer.addView(actionsCard)

        // 4. Recent Calls Card
        val callsCard = makeCard()
        callsCard.addView(makeLabel(ReceptionistStrings.recentCalls, 16f, true, "#111827"))
        callsCard.addView(spacer(8))
        if (isLoading && realCalls.isEmpty()) {
            callsCard.addView(makeLabel("Ładowanie połączeń z Elastic Beanstalk...", 13f, false, "#6B7280"))
        } else if (realCalls.isEmpty()) {
            callsCard.addView(makeLabel(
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
            "missed" -> "#FEE2E2" to "#B91C1C"
            "callback" -> "#FEF3C7" to "#B45309"
            else -> "#D1FAE5" to "#047857"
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
        val sb = StringBuilder()
        call.phone?.let { sb.append("Tel: ").append(it).append("\n") }
        call.summary?.let { sb.append("\n").append(it).append("\n") }
        call.calendarNote?.let { sb.append("\nKalendarz: ").append(it).append("\n") }
        if (!call.transcript.isNullOrEmpty()) {
            sb.append("\n--- Transkrypt ---\n")
            call.transcript.forEach { line ->
                val who = if (line.speaker == "ai" || line.role == "assistant") "Sofia" else "Klient"
                sb.append("$who: ${line.text}\n")
            }
        }
        AlertDialog.Builder(ctx)
            .setTitle(call.name.ifBlank { "Połączenie" })
            .setMessage(sb.toString().ifBlank { "Brak szczegółów" })
            .setPositiveButton("Zmień status") { _, _ ->
                val next = when (call.status) {
                    "answered" -> "callback"
                    "callback" -> "missed"
                    else -> "answered"
                }
                call.status = next
                rebuild()
                scope?.launch {
                    try { ReceptionistApi.updateCallStatus(ctx, call.id, next) } catch (_: Exception) {}
                }
            }
            .setNegativeButton("Zamknij", null)
            .show()
    }

    private fun showForwardingDialog() {
        val ctx = context ?: return
        scope?.launch {
            try {
                val info = ReceptionistApi.getForwarding(ctx)
                AlertDialog.Builder(ctx)
                    .setTitle("Przekierowanie połączeń Twilio")
                    .setMessage(
                        "Numer AI Recepcjonistki: ${info.forwardingNumber}\n\n" +
                            "Gdy nie odbierasz: ${info.codeWhenNoAnswer}\n" +
                            "Wszystkie połączenia: ${info.codeAlways}\n" +
                            "Wyłączenie: ${info.disableCode}"
                    )
                    .setPositiveButton("Wybierz kod (gdy nie odbieram)") { _, _ ->
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(info.codeWhenNoAnswer)}"))
                        startActivity(intent)
                    }
                    .setNegativeButton("Zamknij", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "Nie udało się pobrać kodów: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showPlansDialog() {
        val ctx = context ?: return
        scope?.launch {
            try {
                val plans = ReceptionistApi.listPlans(ctx)
                val msg = plans.joinToString("\n") { "• ${it.name}: R$ ${it.priceBrl}/mies. (${it.minutes} min)" }
                val u = activeUsage
                val header = if (u != null) "Aktywny pakiet: ${u.plan} (${u.minutesLeft} min pozostało)\n\n" else ""
                AlertDialog.Builder(ctx)
                    .setTitle("Pakiety AI Recepcjonistki")
                    .setMessage(header + msg)
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Pay with Stripe") { _, _ ->
                        val plan = plans.firstOrNull() ?: return@setNeutralButton
                        scope?.launch {
                            try {
                                val url = ReceptionistApi.checkoutUrl(ctx, plan.id)
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (e: Exception) {
                                Toast.makeText(ctx, "Stripe checkout failed: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "Błąd pobierania planów: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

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
                setColor(Color.parseColor(if (selected) "#2563EB" else "#F3F4F6"))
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

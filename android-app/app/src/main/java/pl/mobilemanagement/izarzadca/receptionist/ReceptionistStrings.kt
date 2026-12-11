package pl.mobilemanagement.izarzadca.receptionist

import java.util.Locale

/**
 * Multi-language UI strings for Android AI Receptionist (EN, PL, PT, ES).
 */
object ReceptionistStrings {

    private fun lang(): String = Locale.getDefault().language.lowercase(Locale.US)

    fun tr(en: String, pl: String, pt: String, es: String): String = when {
        lang().startsWith("pl") -> pl
        lang().startsWith("pt") -> pt
        lang().startsWith("es") -> es
        else -> en
    }

    val title get() = tr("AI Receptionist (Gemini 4 Live)", "AI Recepcjonistka (Gemini 4 Live)", "Recepcionista IA (Gemini 4 Live)", "Recepcionista IA (Gemini 4 Live)")
    val modeManual get() = tr("I answer", "Odbieram sam", "Eu atendo", "Atiendo yo")
    val modeAuto get() = tr("Auto", "Automat", "Automático", "Automático")
    val modeCalendar get() = tr("Auto-Calendar", "Auto-Kalendarz", "Auto-Agenda", "Auto-Agenda")
    val callsLabel get() = tr("Calls", "Połączenia", "Chamadas", "Llamadas")
    val bookingsLabel get() = tr("Bookings", "Rezerwacje", "Agendamentos", "Reservas")
    val remainingLabel get() = tr("Remaining", "Pozostało", "Restantes", "Restantes")
    val btnLiveCall get() = tr("🎙 Live Voice Call (Gemini 4 Live)", "🎙 Połączenie na żywo (Gemini 4 Live)", "🎙 Chamada ao vivo (Gemini 4 Live)", "🎙 Llamada en vivo (Gemini 4 Live)")
    val btnSettings get() = tr("⚙ Voice, Greeting & Twilio Settings", "⚙ Ustawienia głosu, powitania i Twilio", "⚙ Voz, Saudação e Twilio", "⚙ Voz, Saludo y Twilio")
    val btnForwarding get() = tr("📞 Call Forwarding Codes", "📞 Kody przekierowania połączeń", "📞 Códigos de encaminhamento", "📞 Códigos de desvío")
    val btnPlans get() = tr("💳 Minutes & Subscription Plans", "💳 Pakiet minut i subskrypcja", "💳 Planos e minutos", "💳 Planes y minutos")
    val recentCalls get() = tr("Recent calls", "Ostatnie połączenia", "Chamadas recentes", "Llamadas recientes")
    val syncFailed get() = tr("Saved locally — could not sync with server.", "Zapisano lokalnie — nie udało się zsynchronizować z serwerem.", "Salvo localmente — falha ao sincronizar com o servidor.", "Guardado localmente — no se pudo sincronizar con el servidor.")
}

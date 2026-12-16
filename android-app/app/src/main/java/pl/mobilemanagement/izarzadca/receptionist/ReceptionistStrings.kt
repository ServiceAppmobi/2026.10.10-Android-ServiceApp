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
    val greetingHelp get() = tr(
        "Write how the receptionist should greet callers, e.g. “Hello, thank you for calling [your company]. How can I help you?”. Leave empty for a standard greeting with no company name.",
        "Wpisz, jak recepcjonistka ma witać dzwoniących, np. „Dzień dobry, dziękuję za telefon do [nazwa Twojej firmy]. W czym mogę pomóc?”. Zostaw puste, aby użyć standardowego powitania bez nazwy firmy.",
        "Escreva como a recepcionista deve cumprimentar quem liga, ex.: “Olá, obrigado por ligar para [sua empresa]. Como posso ajudar?”. Deixe vazio para uma saudação padrão, sem nome da empresa.",
        "Escribe cómo debe saludar la recepcionista, ej.: “Hola, gracias por llamar a [tu empresa]. ¿En qué puedo ayudarle?”. Déjalo vacío para un saludo estándar, sin nombre de empresa."
    )
    val greetingHint get() = tr(
        "Hello, thank you for calling [your company]…",
        "Dzień dobry, dziękuję za telefon do [nazwa firmy]…",
        "Olá, obrigado por ligar para [sua empresa]…",
        "Hola, gracias por llamar a [tu empresa]…"
    )
    val syncFailed get() = tr("Saved locally — could not sync with server.", "Zapisano lokalnie — nie udało się zsynchronizować z serwerem.", "Salvo localmente — falha ao sincronizar com o servidor.", "Guardado localmente — no se pudo sincronizar con el servidor.")
}

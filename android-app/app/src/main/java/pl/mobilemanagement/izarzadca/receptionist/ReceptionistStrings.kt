package pl.mobilemanagement.izarzadca.receptionist

import java.util.Locale

/**
 * User-facing AI Receptionist strings for all six app languages:
 * English, Polish, Portuguese, Spanish, German and French.
 */
object ReceptionistStrings {
    private fun lang(): String = Locale.getDefault().language.lowercase(Locale.ROOT)

    fun tr(en: String, pl: String, pt: String, es: String, de: String = en, fr: String = en): String =
        when (lang()) {
            "pl" -> pl
            "pt" -> pt
            "es" -> es
            "de" -> de
            "fr" -> fr
            else -> en
        }

    val liveCallTitle get() = tr("Live call (Gemini 4 Live)", "Połączenie na żywo (Gemini 4 Live)", "Chamada ao vivo (Gemini 4 Live)", "Llamada en vivo (Gemini 4 Live)", "Live-Anruf (Gemini 4 Live)", "Appel en direct (Gemini 4 Live)")
    val connecting get() = tr("Connecting to Gemini 4 Live…", "Łączenie z Gemini 4 Live…", "A ligar ao Gemini 4 Live…", "Conectando con Gemini 4 Live…", "Verbindung zu Gemini 4 Live wird hergestellt…", "Connexion à Gemini 4 Live…")
    val mute get() = tr("Mute microphone", "Wycisz mikrofon", "Silenciar microfone", "Silenciar micrófono", "Mikrofon stummschalten", "Couper le microphone")
    val unmute get() = tr("Unmute microphone", "Włącz mikrofon", "Ativar microfone", "Activar micrófono", "Mikrofon einschalten", "Activer le microphone")
    val endCall get() = tr("End call", "Zakończ", "Terminar chamada", "Finalizar llamada", "Anruf beenden", "Terminer l’appel")
    val connected get() = tr("🟢 Connected to Sofia (Gemini 4 Live) — speak now", "🟢 Połączono z Sofią (Gemini 4 Live) — mów teraz", "🟢 Ligado à Sofia (Gemini 4 Live) — pode falar", "🟢 Conectado con Sofía (Gemini 4 Live): habla ahora", "🟢 Mit Sofia verbunden (Gemini 4 Live) — sprechen Sie jetzt", "🟢 Connecté à Sofia (Gemini 4 Live) — vous pouvez parler")
    val connectionError get() = tr("Connection error: ", "Błąd połączenia: ", "Erro de ligação: ", "Error de conexión: ", "Verbindungsfehler: ", "Erreur de connexion : ")
    val disconnected get() = tr("Disconnected", "Rozłączono", "Desligado", "Desconectado", "Getrennt", "Déconnecté")
    val aiSpeaking get() = tr("🔊 Sofia is speaking…", "🔊 Sofia mówi…", "🔊 A Sofia está a falar…", "🔊 Sofía está hablando…", "🔊 Sofia spricht…", "🔊 Sofia parle…")
    val listening get() = tr("🎙 Listening…", "🎙 Słucham…", "🎙 A ouvir…", "🎙 Escuchando…", "🎙 Ich höre zu…", "🎙 À l’écoute…")
    val microphonePermission get() = tr("Microphone permission is required for a live call.", "Do rozmowy na żywo wymagane jest zezwolenie na mikrofon.", "É necessária autorização do microfone para uma chamada ao vivo.", "Se necesita permiso del micrófono para la llamada en directo.", "Für einen Live-Anruf ist die Mikrofonberechtigung erforderlich.", "L’autorisation du microphone est nécessaire pour un appel en direct.")
    val serverConnectionFailed get() = tr("Could not connect to the server: ", "Nie udało się połączyć z serwerem: ", "Não foi possível ligar ao servidor: ", "No se pudo conectar con el servidor: ", "Verbindung zum Server fehlgeschlagen: ", "Impossible de se connecter au serveur : ")
    val sofia get() = "Sofia: "
    val you get() = tr("You: ", "Ty: ", "Você: ", "Tú: ", "Sie: ", "Vous : ")

    val title get() = tr("AI Receptionist (Gemini 4 Live)", "AI Recepcjonistka (Gemini 4 Live)", "Rececionista IA (Gemini 4 Live)", "Recepcionista IA (Gemini 4 Live)", "KI-Rezeption (Gemini 4 Live)", "Réceptionniste IA (Gemini 4 Live)")
    val modeManual get() = tr("I answer", "Odbieram sam", "Eu atendo", "Atiendo yo", "Ich nehme ab", "Je réponds")
    val modeAuto get() = tr("Auto", "Automat", "Automático", "Automático", "Automatisch", "Automatique")
    val modeCalendar get() = tr("Auto-Calendar", "Auto-Kalendarz", "Auto-Agenda", "Auto-Agenda", "Auto-Kalender", "Agenda automatique")
    val callsLabel get() = tr("Calls", "Połączenia", "Chamadas", "Llamadas", "Anrufe", "Appels")
    val bookingsLabel get() = tr("Bookings", "Rezerwacje", "Marcações", "Reservas", "Buchungen", "Réservations")
    val remainingLabel get() = tr("Remaining", "Pozostało", "Restantes", "Restantes", "Verbleibend", "Restant")
    val btnLiveCall get() = tr("🎙 Live Voice Call (Gemini 4 Live)", "🎙 Połączenie na żywo (Gemini 4 Live)", "🎙 Chamada de voz ao vivo (Gemini 4 Live)", "🎙 Llamada de voz en directo (Gemini 4 Live)", "🎙 Live-Sprachanruf (Gemini 4 Live)", "🎙 Appel vocal en direct (Gemini 4 Live)")
    val btnSettings get() = tr("⚙ Voice, Greeting & Twilio Settings", "⚙ Ustawienia głosu, powitania i Twilio", "⚙ Definições de voz, saudação e Twilio", "⚙ Ajustes de voz, saludo y Twilio", "⚙ Einstellungen für Stimme, Begrüßung und Twilio", "⚙ Paramètres de voix, de message d’accueil et Twilio")
    val btnForwarding get() = tr("📞 Call Forwarding Codes", "📞 Kody przekierowania połączeń", "📞 Códigos de reencaminhamento", "📞 Códigos de desvío de llamadas", "📞 Codes zur Anrufweiterleitung", "📞 Codes de renvoi d’appel")
    val btnPlans get() = tr("💳 Minutes & Subscription Plans", "💳 Pakiet minut i subskrypcja", "💳 Minutos e planos de subscrição", "💳 Minutos y planes de suscripción", "💳 Minuten und Abonnements", "💳 Minutes et forfaits")
    val recentCalls get() = tr("Recent calls", "Ostatnie połączenia", "Chamadas recentes", "Llamadas recientes", "Letzte Anrufe", "Appels récents")
    val greetingHelp get() = tr(
        "Write how the receptionist should greet callers, e.g. “Hello, thank you for calling [your company]. How can I help you?”. Leave empty for a standard greeting with no company name.",
        "Wpisz, jak recepcjonistka ma witać dzwoniących, np. „Dzień dobry, dziękuję za telefon do [nazwa firmy]. W czym mogę pomóc?”. Zostaw puste, aby użyć standardowego powitania bez nazwy firmy.",
        "Escreva como a rececionista deve cumprimentar quem liga, por exemplo: “Olá, obrigado por ligar para [a sua empresa]. Como posso ajudar?”. Deixe vazio para usar a saudação padrão sem o nome da empresa.",
        "Escribe cómo debe saludar la recepcionista, por ejemplo: “Hola, gracias por llamar a [tu empresa]. ¿En qué puedo ayudarte?”. Déjalo vacío para usar el saludo estándar sin nombre de empresa.",
        "Schreiben Sie, wie die Rezeption Anrufer begrüßen soll, z. B. „Guten Tag, danke für Ihren Anruf bei [Ihrem Unternehmen]. Wie kann ich helfen?“. Leer lassen für die Standardbegrüßung ohne Firmennamen.",
        "Indiquez comment la réceptionniste doit accueillir les appelants, par exemple : « Bonjour, merci d’avoir appelé [votre entreprise]. Comment puis-je vous aider ? ». Laissez vide pour utiliser le message standard sans nom d’entreprise."
    )
    val greetingHint get() = tr("Hello, thank you for calling [your company]…", "Dzień dobry, dziękuję za telefon do [nazwa firmy]…", "Olá, obrigado por ligar para [a sua empresa]…", "Hola, gracias por llamar a [tu empresa]…", "Guten Tag, danke für Ihren Anruf bei [Ihrem Unternehmen]…", "Bonjour, merci d’avoir appelé [votre entreprise]…")
    val syncFailed get() = tr("Saved locally — could not sync with server.", "Zapisano lokalnie — nie udało się zsynchronizować z serwerem.", "Guardado localmente — não foi possível sincronizar com o servidor.", "Guardado localmente — no se pudo sincronizar con el servidor.", "Lokal gespeichert — Synchronisierung mit dem Server fehlgeschlagen.", "Enregistré localement — impossible de synchroniser avec le serveur.")
}

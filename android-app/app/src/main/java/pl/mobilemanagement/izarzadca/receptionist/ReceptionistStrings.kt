package pl.mobilemanagement.izarzadca.receptionist

import java.util.Locale

/** User-facing AI Receptionist strings. All 14 supported app locales are recognized. */
object ReceptionistStrings {
    private fun lang(): String {
        val locale = Locale.getDefault()
        return when (locale.language.lowercase(Locale.ROOT)) {
            "zh" -> if (locale.script.equals("Hant", true) || locale.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
            "en", "pl", "pt", "es", "de", "fr", "nl", "it", "ru", "tr", "ja", "uk" -> locale.language.lowercase(Locale.ROOT)
            else -> "en"
        }
    }

    fun tr(
        en: String, pl: String, pt: String, es: String, de: String = en, fr: String = en,
        nl: String = en, it: String = en, ru: String = en, trText: String = en,
        ja: String = en, zhHans: String = en, zhHant: String = en, uk: String = en
    ): String = when (lang()) {
        "pl" -> pl
        "pt" -> pt
        "es" -> es
        "de" -> de
        "fr" -> fr
        "nl" -> nl
        "it" -> it
        "ru" -> ru
        "tr" -> trText
        "ja" -> ja
        "zh-Hans" -> zhHans
        "zh-Hant" -> zhHant
        "uk" -> uk
        else -> en
    }

    val liveCallTitle get() = tr("Live call (Gemini 4 Live)", "Połączenie na żywo (Gemini 4 Live)", "Chamada ao vivo (Gemini 4 Live)", "Llamada en vivo (Gemini 4 Live)", "Live-Anruf (Gemini 4 Live)", "Appel en direct (Gemini 4 Live)")
    val connecting get() = tr("Connecting to Gemini 4 Live…", "Łączenie z Gemini 4 Live…", "A ligar ao Gemini 4 Live…", "Conectando con Gemini 4 Live…", "Verbindung zu Gemini 4 Live wird hergestellt…", "Connexion à Gemini 4 Live…", "Verbinden met Gemini 4 Live…", "Connessione a Gemini 4 Live…", "Łączenie z Gemini 4 Live…", "Gemini 4 Live bağlantısı kuruluyor…", "Gemini 4 Live に接続中…", "正在连接 Gemini 4 Live…", "正在連線至 Gemini 4 Live…", "Підключення до Gemini 4 Live…")
    val mute get() = tr("Mute microphone", "Wycisz mikrofon", "Silenciar microfone", "Silenciar micrófono", "Mikrofon stummschalten", "Couper le microphone", "Microfoon dempen", "Disattiva microfono", "Отключить микрофон", "Mikrofonu sessize al", "マイクをミュート", "静音麦克风", "將麥克風靜音", "Вимкнути мікрофон")
    val unmute get() = tr("Unmute microphone", "Włącz mikrofon", "Ativar microfone", "Activar micrófono", "Mikrofon einschalten", "Activer le microphone", "Microfoon inschakelen", "Attiva microfono", "Включить микрофон", "Mikrofonun sesini aç", "マイクのミュートを解除", "取消麦克风静音", "取消麥克風靜音", "Увімкнути мікрофон")
    val endCall get() = tr("End call", "Zakończ", "Terminar chamada", "Finalizar llamada", "Anruf beenden", "Terminer l’appel", "Gesprek beëindigen", "Termina chiamata", "Завершить вызов", "Aramayı bitir", "通話を終了", "结束通话", "結束通話", "Завершити виклик")
    val connected get() = tr("🟢 Connected to Sofia (Gemini 4 Live) — speak now", "🟢 Połączono z Sofią (Gemini 4 Live) — mów teraz", "🟢 Ligado à Sofia (Gemini 4 Live) — pode falar", "🟢 Conectado con Sofía (Gemini 4 Live): habla ahora", "🟢 Mit Sofia verbunden (Gemini 4 Live) — sprechen Sie jetzt", "🟢 Connecté à Sofia (Gemini 4 Live) — vous pouvez parler")
    val connectionError get() = tr("Connection error: ", "Błąd połączenia: ", "Erro de ligação: ", "Error de conexión: ", "Verbindungsfehler: ", "Erreur de connexion : ")
    val disconnected get() = tr("Disconnected", "Rozłączono", "Desligado", "Desconectado", "Getrennt", "Déconnecté", "Verbinding verbroken", "Disconnesso", "Отключено", "Bağlantı kesildi", "切断されました", "已断开连接", "已中斷連線", "З’єднання розірвано")
    val aiSpeaking get() = tr("🔊 Sofia is speaking…", "🔊 Sofia mówi…", "🔊 A Sofia está a falar…", "🔊 Sofía está hablando…", "🔊 Sofia spricht…", "🔊 Sofia parle…")
    val listening get() = tr("🎙 Listening…", "🎙 Słucham…", "🎙 A ouvir…", "🎙 Escuchando…", "🎙 Ich höre zu…", "🎙 À l’écoute…", "🎙 Luisteren…", "🎙 In ascolto…", "🎙 Прослушивание…", "🎙 Dinleniyor…", "🎙 聞いています…", "🎙 正在聆听…", "🎙 正在聆聽…", "🎙 Слухаю…")
    val microphonePermission get() = tr("Microphone permission is required for a live call.", "Do rozmowy na żywo wymagane jest zezwolenie na mikrofon.", "É necessária autorização do microfone para uma chamada ao vivo.", "Se necesita permiso del micrófono para la llamada en directo.", "Für einen Live-Anruf ist die Mikrofonberechtigung erforderlich.", "L’autorisation du microphone est nécessaire pour un appel en direct.")
    val serverConnectionFailed get() = tr("Could not connect to the server: ", "Nie udało się połączyć z serwerem: ", "Não foi possível ligar ao servidor: ", "No se pudo conectar con el servidor: ", "Verbindung zum Server fehlgeschlagen: ", "Impossible de se connecter au serveur : ")
    val sofia get() = "Sofia: "
    val you get() = tr("You: ", "Ty: ", "Você: ", "Tú: ", "Sie: ", "Vous : ")

    val title get() = tr("AI Receptionist (Gemini 4 Live)", "AI Recepcjonistka (Gemini 4 Live)", "Rececionista IA (Gemini 4 Live)", "Recepcionista IA (Gemini 4 Live)", "KI-Rezeption (Gemini 4 Live)", "Réceptionniste IA (Gemini 4 Live)", "AI-receptionist (Gemini 4 Live)", "Receptionist AI (Gemini 4 Live)", "ИИ-администратор (Gemini 4 Live)", "Yapay Zekâ Resepsiyonisti (Gemini 4 Live)", "AI受付 (Gemini 4 Live)", "AI 接待员 (Gemini 4 Live)", "AI 接待員 (Gemini 4 Live)", "ШІ-адміністратор (Gemini 4 Live)")
    val modeManual get() = tr("I answer", "Odbieram sam", "Eu atendo", "Atiendo yo", "Ich nehme ab", "Je réponds", "Ik neem op", "Rispondo io", "Отвечаю сам", "Ben cevaplıyorum", "自分で応答", "我接听", "我接聽", "Я відповідаю")
    val modeAuto get() = tr("Auto", "Automat", "Automático", "Automático", "Automatisch", "Automatique", "Automatisch", "Automatico", "Автоматически", "Otomatik", "自動", "自动", "自動", "Автоматично")
    val modeCalendar get() = tr("Auto-Calendar", "Auto-Kalendarz", "Auto-Agenda", "Auto-Agenda", "Auto-Kalender", "Agenda automatique", "Auto-agenda", "Agenda automatica", "Автокалендарь", "Otomatik takvim", "自動カレンダー", "自动日历", "自動行事曆", "Автокалендар")
    val callsLabel get() = tr("Calls", "Połączenia", "Chamadas", "Llamadas", "Anrufe", "Appels", "Gesprekken", "Chiamate", "Звонки", "Aramalar", "通話", "通话", "通話", "Дзвінки")
    val bookingsLabel get() = tr("Bookings", "Rezerwacje", "Marcações", "Reservas", "Buchungen", "Réservations", "Boekingen", "Prenotazioni", "Бронирования", "Rezervasyonlar", "予約", "预订", "預約", "Бронювання")
    val remainingLabel get() = tr("Remaining", "Pozostało", "Restantes", "Restantes", "Verbleibend", "Restant", "Resterend", "Rimanenti", "Осталось", "Kalan", "残り", "剩余", "剩餘", "Залишилося")
    val btnLiveCall get() = tr("🎙 Live Voice Call (Gemini 4 Live)", "🎙 Połączenie na żywo (Gemini 4 Live)", "🎙 Chamada de voz ao vivo (Gemini 4 Live)", "🎙 Llamada de voz en directo (Gemini 4 Live)", "🎙 Live-Sprachanruf (Gemini 4 Live)", "🎙 Appel vocal en direct (Gemini 4 Live)")
    val btnSettings get() = tr("⚙ Voice, Greeting & Twilio Settings", "⚙ Ustawienia głosu, powitania i Twilio", "⚙ Definições de voz, saudação e Twilio", "⚙ Ajustes de voz, saludo y Twilio", "⚙ Einstellungen für Stimme, Begrüßung und Twilio", "⚙ Paramètres de voix, de message d’accueil et Twilio")
    val btnForwarding get() = tr("📞 Call Forwarding Codes", "📞 Kody przekierowania połączeń", "📞 Códigos de reencaminhamento", "📞 Códigos de desvío de llamadas", "📞 Codes zur Anrufweiterleitung", "📞 Codes de renvoi d’appel")
    val btnPlans get() = tr("💳 Minutes & Subscription Plans", "💳 Pakiet minut i subskrypcja", "💳 Minutos e planos de subscrição", "💳 Minutos y planes de suscripción", "💳 Minuten und Abonnements", "💳 Minutes et forfaits")
    val recentCalls get() = tr("Recent calls", "Ostatnie połączenia", "Chamadas recentes", "Llamadas recientes", "Letzte Anrufe", "Appels récents", "Recente gesprekken", "Chiamate recenti", "Последние звонки", "Son aramalar", "最近の通話", "最近通话", "最近通話", "Останні дзвінки")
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

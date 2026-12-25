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

    // Supplementary translations for older call sites that still provide only EN/PL/PT/ES.
    // These are applied only to exact English source strings; newer call sites with 14 values
    // continue to use their explicit translations.
    private val supplemental: Map<String, Map<String, String>> = mapOf(
        "Not configured" to mapOf("de" to "Nicht konfiguriert", "fr" to "Non configuré", "nl" to "Niet ingesteld", "it" to "Non configurato", "ru" to "Не настроено", "tr" to "Yapılandırılmadı", "ja" to "未設定", "zh-Hans" to "尚未配置", "zh-Hant" to "尚未設定", "uk" to "Не налаштовано"),
        "Help & setup guide" to mapOf("de" to "Hilfe und Einrichtungsanleitung", "fr" to "Aide et guide de configuration", "nl" to "Hulp en installatiehandleiding", "it" to "Guida e configurazione", "ru" to "Помощь и настройка", "tr" to "Yardım ve kurulum kılavuzu", "ja" to "ヘルプと設定ガイド", "zh-Hans" to "帮助与设置指南", "zh-Hant" to "說明與設定指南", "uk" to "Довідка та налаштування"),
        "Pay once with PIX QR" to mapOf("de" to "Einmalig mit PIX-QR bezahlen", "fr" to "Payer une fois avec PIX QR", "nl" to "Eenmalig betalen met PIX QR", "it" to "Paga una volta con PIX QR", "ru" to "Разовая оплата через PIX QR", "tr" to "PIX QR ile tek seferlik öde", "ja" to "PIX QRで1回払い", "zh-Hans" to "使用 PIX QR 一次性付款", "zh-Hant" to "使用 PIX QR 一次性付款", "uk" to "Разова оплата через PIX QR"),
        "AI Receptionist — Help" to mapOf("de" to "KI-Rezeption – Hilfe", "fr" to "Réceptionniste IA – Aide", "nl" to "AI-receptionist – Help", "it" to "Receptionist IA — Aiuto", "ru" to "ИИ-администратор — помощь", "tr" to "Yapay zekâ resepsiyonisti — Yardım", "ja" to "AI受付 — ヘルプ", "zh-Hans" to "AI 接待员 — 帮助", "zh-Hant" to "AI 接待員 — 說明", "uk" to "AI-адміністратор — Довідка"),
        "Close" to mapOf("de" to "Schließen", "fr" to "Fermer", "nl" to "Sluiten", "it" to "Chiudi", "ru" to "Закрыть", "tr" to "Kapat", "ja" to "閉じる", "zh-Hans" to "关闭", "zh-Hant" to "關閉", "uk" to "Закрити"),
        "/month" to mapOf("de" to "/Monat", "fr" to "/mois", "nl" to "/maand", "it" to "/mese", "ru" to "/мес.", "tr" to "/ay", "ja" to "/月", "zh-Hans" to "/月", "zh-Hant" to "/月", "uk" to "/міс."),
        "Card: recurring monthly subscription. PIX: one-time payment for one month; renew manually." to mapOf("de" to "Karte: monatliches Abo mit automatischer Verlängerung. PIX: einmalige Zahlung für einen Monat; manuelle Verlängerung.", "fr" to "Carte : abonnement mensuel récurrent. PIX : paiement unique pour un mois, à renouveler manuellement.", "nl" to "Kaart: maandelijks abonnement met automatische verlenging. PIX: eenmalige betaling voor één maand; handmatig verlengen.", "it" to "Carta: abbonamento mensile ricorrente. PIX: pagamento singolo per un mese, da rinnovare manualmente.", "ru" to "Карта: ежемесячная подписка с автопродлением. PIX: разовая оплата за месяц с ручным продлением.", "tr" to "Kart: otomatik yenilenen aylık abonelik. PIX: manuel yenilemeli tek aylık ödeme.", "ja" to "カード：毎月自動更新。PIX：1か月分の一回払いで、更新は手動です。", "zh-Hans" to "银行卡：按月自动续订。PIX：一次支付一个月，需手动续订。", "zh-Hant" to "信用卡：每月自動續訂。PIX：一次支付一個月，須手動續訂。", "uk" to "Картка: щомісячна підписка з автоподовженням. PIX: разова оплата за місяць із ручним поновленням."),
        "AI Receptionist — monthly subscription" to mapOf("de" to "KI-Rezeption – Monatsabo", "fr" to "Réceptionniste IA – abonnement mensuel", "nl" to "AI-receptionist – maandelijks abonnement", "it" to "Receptionist IA — abbonamento mensile", "ru" to "ИИ-администратор — месячная подписка", "tr" to "Yapay zekâ resepsiyonisti — aylık abonelik", "ja" to "AI受付 — 月額サブスクリプション", "zh-Hans" to "AI 接待员 — 月度订阅", "zh-Hant" to "AI 接待員 — 月訂閱", "uk" to "AI-адміністратор — місячна підписка"),
        "Cancel subscription" to mapOf("de" to "Abonnement kündigen", "fr" to "Annuler l’abonnement", "nl" to "Abonnement opzeggen", "it" to "Annulla abbonamento", "ru" to "Отменить подписку", "tr" to "Aboneliği iptal et", "ja" to "サブスクリプションを解約", "zh-Hans" to "取消订阅", "zh-Hant" to "取消訂閱", "uk" to "Скасувати підписку"),
        "Cancel subscription?" to mapOf("de" to "Abonnement kündigen?", "fr" to "Annuler l’abonnement ?", "nl" to "Abonnement opzeggen?", "it" to "Annullare l’abbonamento?", "ru" to "Отменить подписку?", "tr" to "Abonelik iptal edilsin mi?", "ja" to "サブスクリプションを解約しますか？", "zh-Hans" to "要取消订阅吗？", "zh-Hant" to "要取消訂閱嗎？", "uk" to "Скасувати підписку?"),
        "Auto-renewal stops; access continues until the end of the paid period." to mapOf("de" to "Die automatische Verlängerung endet; der Zugriff bleibt bis zum Ende des bezahlten Zeitraums bestehen.", "fr" to "Le renouvellement automatique s’arrête ; l’accès reste actif jusqu’à la fin de la période payée.", "nl" to "Automatische verlenging stopt; toegang blijft actief tot het einde van de betaalde periode.", "it" to "Il rinnovo automatico si interrompe; l’accesso resta attivo fino alla fine del periodo pagato.", "ru" to "Автопродление отключится; доступ сохранится до конца оплаченного периода.", "tr" to "Otomatik yenileme durur; erişim ödenen dönemin sonuna kadar sürer.", "ja" to "自動更新は停止しますが、有料期間の終了までは引き続き利用できます。", "zh-Hans" to "自动续订将停止；您仍可使用至已付款周期结束。", "zh-Hant" to "自動續訂將停止；您仍可使用至已付款週期結束。", "uk" to "Автоподовження припиниться; доступ збережеться до кінця оплаченого періоду."),
        "Subscription will cancel at period end" to mapOf("de" to "Das Abonnement endet zum Periodenende", "fr" to "L’abonnement prendra fin à la fin de la période", "nl" to "Abonnement stopt aan het einde van de periode", "it" to "L’abbonamento terminerà alla fine del periodo", "ru" to "Подписка завершится в конце периода", "tr" to "Abonelik dönem sonunda sona erecek", "ja" to "サブスクリプションは期間終了時に解約されます", "zh-Hans" to "订阅将在周期结束时取消", "zh-Hant" to "訂閱將於週期結束時取消", "uk" to "Підписку буде скасовано наприкінці періоду"),
        "Keep subscription" to mapOf("de" to "Abonnement behalten", "fr" to "Conserver l’abonnement", "nl" to "Abonnement behouden", "it" to "Mantieni abbonamento", "ru" to "Оставить подписку", "tr" to "Aboneliği sürdür", "ja" to "購読を継続", "zh-Hans" to "保留订阅", "zh-Hant" to "保留訂閱", "uk" to "Залишити підписку")
    )

    fun tr(
        en: String, pl: String, pt: String, es: String, de: String = en, fr: String = en,
        nl: String = en, it: String = en, ru: String = en, trText: String = en,
        ja: String = en, zhHans: String = en, zhHant: String = en, uk: String = en
    ): String {
        val current = lang()
        supplemental[en]?.get(current)?.let { return it }
        return when (current) {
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

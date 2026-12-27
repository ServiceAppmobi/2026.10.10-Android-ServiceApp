package pl.mobilemanagement.izarzadca.receptionist

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.content.Intent
import pl.mobilemanagement.izarzadca.start_screen.LoginOrRegisterActivity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android Settings screen for AI Receptionist: natural Gemini 4 Live voice picker + real WAV preview,
 * greeting text, working hours, transfer phone, SMS/WhatsApp/Push toggles, synced to the shared .NET 10 mobile API on AWS ECS/Fargate.
 */
class ReceptionistSettingsActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var businessNameInput: EditText
    private lateinit var receptionistNameInput: EditText
    private lateinit var servicesInput: EditText
    private lateinit var pricingInput: EditText
    private lateinit var saveSettingsButton: Button
    private var businessProfileLoaded = false
    private lateinit var greetingInput: EditText
    private lateinit var hoursInput: EditText
    private lateinit var transferInput: EditText
    private lateinit var businessPhoneInput: EditText
    private lateinit var smsSwitch: Switch
    private lateinit var waSwitch: Switch
    private lateinit var waConsentSwitch: Switch
    private lateinit var pushSwitch: Switch
    private lateinit var voiceButtonsContainer: LinearLayout
    private lateinit var previewBtn: Button

    private var mediaPlayer: MediaPlayer? = null
    private var selectedVoice: String = "Aoede"
    private var availableVoices: List<ReceptionistApi.VoiceChoice> = ReceptionistApi.curatedVoices
    private val selectedLanguages = linkedSetOf<String>()
    private val languageSwitches = linkedMapOf<String, Switch>()
    private var syncingLanguages = false
    private var deviceCalendarSwitch: Switch? = null
    private val deviceCalendarPermissionRequest = 7304
    private data class WorkingDay(var enabled: Boolean, var startHour: Int, var startMinute: Int, var endHour: Int, var endMinute: Int)
    private val dayNames = listOf(
        ReceptionistStrings.tr("Mon", "Pon", "Seg", "Lun", "Mo", "Lun", "Ma", "Lun", "Пн", "Pzt", "月", "周一", "週一", "Пн"),
        ReceptionistStrings.tr("Tue", "Wt", "Ter", "Mar", "Di", "Mar", "Di", "Mar", "Вт", "Sal", "火", "周二", "週二", "Вт"),
        ReceptionistStrings.tr("Wed", "Śr", "Qua", "Mié", "Mi", "Mer", "Wo", "Mer", "Ср", "Çar", "水", "周三", "週三", "Ср"),
        ReceptionistStrings.tr("Thu", "Czw", "Qui", "Jue", "Do", "Jeu", "Do", "Gio", "Чт", "Per", "木", "周四", "週四", "Чт"),
        ReceptionistStrings.tr("Fri", "Pt", "Sex", "Vie", "Fr", "Ven", "Vr", "Ven", "Пт", "Cum", "金", "周五", "週五", "Пт"),
        ReceptionistStrings.tr("Sat", "Sob", "Sáb", "Sáb", "Sa", "Sam", "Za", "Sab", "Сб", "Cmt", "土", "周六", "週六", "Сб"),
        ReceptionistStrings.tr("Sun", "Niedz", "Dom", "Dom", "So", "Dim", "Zo", "Dom", "Вс", "Paz", "日", "周日", "週日", "Нд")
    )
    private val weeklySchedule = mutableListOf<WorkingDay>()
    // If server hours use a format the weekly editor cannot safely parse,
    // keep the server text intact and require direct text editing instead.
    private var weeklyScheduleNeedsManualReview = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ReceptionistApi.hasAuthenticatedLogin(this)) {
            Toast.makeText(
                this,
                ReceptionistStrings.tr("Sign in to open AI Receptionist settings.", "Zaloguj się, aby otworzyć ustawienia AI Recepcjonistki.", "Inicie sessão para abrir as definições da rececionista IA.", "Inicia sesión para abrir los ajustes de la recepcionista IA.", "Melden Sie sich an, um die Einstellungen der KI-Rezeption zu öffnen.", "Connectez-vous pour ouvrir les paramètres de la réceptionniste IA.", "Log in om de instellingen van de AI-receptionist te openen.", "Accedi per aprire le impostazioni della receptionist IA.", "Войдите, чтобы открыть настройки ИИ-администратора.", "Yapay zekâ resepsiyonist ayarlarını açmak için giriş yapın.", "AI受付の設定を開くにはログインしてください。", "请登录以打开 AI 接待员设置。", "請登入以開啟 AI 接待員設定。", "Увійдіть, щоб відкрити налаштування ШІ-адміністратора."),
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(this, LoginOrRegisterActivity::class.java))
            finish()
            return
        }
        title = ReceptionistStrings.tr("AI Receptionist settings", "Ustawienia AI Recepcjonistki", "Definições da rececionista IA", "Ajustes de la recepcionista IA", "Einstellungen der KI-Rezeption", "Paramètres de la réceptionniste IA", "Instellingen AI-receptionist", "Impostazioni receptionist IA", "Настройки ИИ-администратора", "Yapay zekâ resepsiyonist ayarları", "AI受付の設定", "AI 接待员设置", "AI 接待員設定", "Налаштування ШІ-адміністратора")
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (intent?.data?.scheme == "serviceapp") {
            when (intent.data?.host) {
                "calendar-connected" -> {
                    // A custom URI can be launched by any installed app. Never
                    // treat it as proof that Google's OAuth flow completed.
                    ReceptionistApi.setGoogleCalendarConnected(this, false)
                    Toast.makeText(
                        this,
                        ReceptionistStrings.text("Google returned to the app, but the server has not confirmed the connection yet. Status remains inactive."),
                        Toast.LENGTH_LONG
                    ).show()
                }
                "billing-success" -> {
                    Toast.makeText(this, ReceptionistStrings.tr("Verifying Stripe payment…", "Weryfikuję płatność Stripe…", "A verificar o pagamento Stripe…", "Verificando el pago de Stripe…", "Stripe-Zahlung wird überprüft…", "Vérification du paiement Stripe…", "Stripe-betaling controleren…", "Verifica del pagamento Stripe…", "Проверка платежа Stripe…", "Stripe ödemesi doğrulanıyor…", "Stripeの支払いを確認中…", "正在验证 Stripe 付款…", "正在驗證 Stripe 付款…", "Перевірка платежу Stripe…"), Toast.LENGTH_LONG).show()
                    scope.launch {
                        try {
                            val usage = ReceptionistApi.getUsage(this@ReceptionistSettingsActivity)
                            val active = usage.hasPaidPlan
                            Toast.makeText(
                                this@ReceptionistSettingsActivity,
                                if (active) ReceptionistStrings.text("Subscription activated.") else ReceptionistStrings.text("Payment pending confirmation."),
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (e: Exception) {
                            Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Could not verify payment: ") + e.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }

        selectedVoice = ReceptionistApi.getVoiceName(this)
        loadWeeklySchedule()
        selectedLanguages.clear()
        selectedLanguages.addAll(ReceptionistApi.getAcceptedLanguageCodes(this))

        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#F5F7FA")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)

        // 1. Natural Gemini 4 Live Voice Card
        val voiceCard = makeCard()
        voiceCard.addView(makeLabel(ReceptionistStrings.tr("Natural voice (Gemini 4 Live)", "Naturalny głos (Gemini 4 Live)", "Voz natural (Gemini 4 Live)", "Voz natural (Gemini 4 Live)", "Natürliche Stimme (Gemini 4 Live)", "Voix naturelle (Gemini 4 Live)", "Natuurlijke stem (Gemini 4 Live)", "Voce naturale (Gemini 4 Live)", "Естественный голос (Gemini 4 Live)", "Doğal ses (Gemini 4 Live)", "自然な音声 (Gemini 4 Live)", "自然语音 (Gemini 4 Live)", "自然語音 (Gemini 4 Live)", "Природний голос (Gemini 4 Live)"), 16f, true))
        voiceCard.addView(makeLabel("Wybierz ludzki głos używany w połączeniach Twilio i testach na żywo.", 12f, false, "#6B7280"))
        voiceButtonsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        rebuildVoiceButtons()
        voiceCard.addView(voiceButtonsContainer)

        previewBtn = makeButton(ReceptionistStrings.tr("🔊 Preview natural Gemini voice", "🔊 Odsłuchaj naturalny głos Gemini", "🔊 Pré-visualizar a voz natural Gemini", "🔊 Escuchar voz natural de Gemini", "🔊 Natürliche Gemini-Stimme anhören", "🔊 Écouter la voix naturelle Gemini", "🔊 Natuurlijke Gemini-stem beluisteren", "🔊 Ascolta la voce naturale Gemini", "🔊 Прослушать естественный голос Gemini", "🔊 Doğal Gemini sesini dinle", "🔊 Geminiの自然な音声を試聴", "🔊 试听 Gemini 自然语音", "🔊 試聽 Gemini 自然語音", "🔊 Прослухати природний голос Gemini"), "#EFF6FF", "#1D4ED8") {
            playGeminiVoicePreview()
        }
        voiceCard.addView(previewBtn)
        root.addView(voiceCard)

        // 2. Greeting & Hours & Transfer Phone
        val cfgCard = makeCard()
        cfgCard.addView(makeLabel(ReceptionistStrings.tr("Receptionist greeting", "Powitanie Recepcjonistki", "Saudação da rececionista", "Saludo de la recepcionista", "Begrüßung der Rezeption", "Message d’accueil de la réceptionniste", "Begroeting receptionist", "Saluto della receptionist", "Приветствие администратора", "Resepsiyonist selamlaması", "受付の挨拶", "接待员问候语", "接待員問候語", "Привітання адміністратора"), 15f, true))
        greetingInput = makeInput(ReceptionistApi.getGreeting(this), 3)
        greetingInput.hint = ReceptionistStrings.greetingHint
        cfgCard.addView(greetingInput)
        cfgCard.addView(makeLabel(ReceptionistStrings.greetingHelp, 12f, false, "#6B7280")
            .apply { setPadding(0, dp(6), 0, 0) })

        cfgCard.addView(makeLabel(ReceptionistStrings.tr("Working hours", "Godziny pracy", "Horário de funcionamento", "Horario laboral", "Arbeitszeiten", "Heures de travail", "Werktijden", "Orari di lavoro", "Рабочие часы", "Çalışma saatleri", "営業時間", "工作时间", "工作時間", "Робочі години"), 15f, true).apply { setPadding(0, dp(12), 0, 0) })
        hoursInput = makeInput(ReceptionistApi.getWorkHours(this), 1)
        cfgCard.addView(hoursInput)
        cfgCard.addView(makeButton(ReceptionistStrings.tr("Edit weekly schedule", "Edytuj tygodniowy grafik", "Editar horário semanal", "Editar horario semanal", "Wochenplan bearbeiten", "Modifier le planning hebdomadaire", "Weekrooster bewerken", "Modifica orario settimanale", "Изменить недельное расписание", "Haftalık programı düzenle", "週間スケジュールを編集", "编辑每周时间表", "編輯每週時間表", "Редагувати тижневий графік"), "#EFF6FF", "#1D4ED8") {
            showWeeklyScheduleDialog()
        })

        cfgCard.addView(makeLabel(ReceptionistStrings.tr("Forwarding number (your phone)", "Numer przekierowania (Twój telefon)", "Número de reencaminhamento (o seu telefone)", "Número de desvío (tu teléfono)", "Weiterleitungsnummer (Ihr Telefon)", "Numéro de transfert (votre téléphone)", "Doorschakelnummer (uw telefoon)", "Numero di inoltro (il tuo telefono)", "Номер переадресации (ваш телефон)", "Yönlendirme numarası (telefonunuz)", "転送先番号（あなたの電話）", "转接号码（您的电话）", "轉接號碼（您的電話）", "Номер переадресації (ваш телефон)"), 15f, true).apply { setPadding(0, dp(12), 0, 0) })
        businessPhoneInput = makeInput("", 1)
        cfgCard.addView(makeLabel(ReceptionistStrings.tr(
            "Existing business phone number (the number customers call)",
            "Obecny numer telefonu firmy (numer, na który dzwonią klienci)",
            "Número atual da empresa (para o qual os clientes ligam)",
            "Número actual de la empresa (al que llaman los clientes)",
            "Bestehende geschäftliche Telefonnummer (die Kunden anrufen)",
            "Numéro professionnel actuel (appelé par les clients)",
            "Bestaand zakelijk telefoonnummer (dat klanten bellen)",
            "Numero aziendale attuale (che i clienti chiamano)",
            "Текущий номер компании (на который звонят клиенты)",
            "Mevcut iş telefonu (müşterilerin aradığı numara)",
            "現在の会社の電話番号（お客様がかける番号）",
            "现有企业电话号码（客户拨打的号码）",
            "現有企業電話號碼（客戶撥打的號碼）",
            "Поточний номер компанії (на який телефонують клієнти)"
        ), 14f, true).apply { setPadding(0, dp(12), 0, 0) })
        cfgCard.addView(businessPhoneInput)
        cfgCard.addView(makeLabel(ReceptionistStrings.tr(
            "Enter your existing business number in international format, including country code. Your carrier forwards calls to the shared AI Agent number.",
            "Wpisz obecny numer firmy w formacie międzynarodowym z numerem kraju. Operator przekierowuje połączenia na wspólny numer AI Agenta.",
            "Mantenha este número. A operadora encaminha chamadas para o número compartilhado do Agente de IA.",
            "Conserva este número. Tu operador desvía las llamadas al número compartido del agente de IA.",
            "Diese Nummer bleibt bestehen. Ihr Anbieter leitet Anrufe an die gemeinsame KI-Agent-Nummer weiter.",
            "Conservez ce numéro. Votre opérateur transfère les appels vers le numéro partagé de l’agent IA.",
            "Behoud dit nummer. Je provider schakelt oproepen door naar het gedeelde AI-agentnummer.",
            "Mantieni questo numero. L'operatore inoltra le chiamate al numero condiviso dell'agente IA.",
            "Сохраните этот номер. Оператор переадресует вызовы на общий номер ИИ-агента.",
            "Bu numarayı koruyun. Operatör aramaları paylaşılan AI Agent numarasına yönlendirir.",
            "この番号を維持してください。通信事業者が共有AIエージェント番号へ転送します。",
            "保留此号码。运营商会将来电转接到共享 AI Agent 号码。",
            "保留此號碼。電信業者會將來電轉接至共用 AI Agent 號碼。",
            "Збережіть цей номер. Оператор переадресовує дзвінки на спільний номер AI-агента."
        ), 12f, false))
        transferInput = makeInput(ReceptionistApi.getTransferPhone(this), 1)
        cfgCard.addView(transferInput)

        val businessCard = makeCard()
        businessCard.addView(makeLabel(ReceptionistStrings.tr("Business and services", "Firma i usługi", "Empresa e serviços", "Empresa y servicios", "Unternehmen und Leistungen", "Entreprise et services", "Bedrijf en diensten", "Azienda e servizi", "Компания и услуги", "Şirket ve hizmetler", "会社とサービス", "企业和服务", "企業與服務", "Компанія та послуги"), 15f, true))
        businessCard.addView(makeLabel(ReceptionistStrings.tr("This information helps the AI answer customer questions about your services and prices.", "Te informacje pomagają AI odpowiadać na pytania klientów o ofertę i ceny.", "Estas informações ajudam a IA a responder a perguntas dos clientes sobre serviços e preços.", "Esta información ayuda a la IA a responder preguntas de los clientes sobre servicios y precios.", "Diese Angaben helfen der KI, Kundenfragen zu Leistungen und Preisen zu beantworten.", "Ces informations aident l’IA à répondre aux questions des clients sur les services et les prix.", "Deze informatie helpt de AI vragen van klanten over diensten en prijzen te beantwoorden.", "Queste informazioni aiutano l’IA a rispondere alle domande dei clienti su servizi e prezzi.", "Эта информация помогает ИИ отвечать на вопросы клиентов об услугах и ценах.", "Bu bilgiler yapay zekânın müşterilerin hizmetler ve fiyatlar hakkındaki sorularını yanıtlamasına yardımcı olur.", "この情報は、サービスや料金に関するお客様の質問にAIが回答するために役立ちます。", "这些信息可帮助 AI 回答客户有关服务和价格的问题。", "這些資訊可協助 AI 回答客戶關於服務與價格的問題。", "Ця інформація допомагає ШІ відповідати на запитання клієнтів про послуги та ціни。"), 12f, false, "#6B7280"))
        businessNameInput = makeInput("ServiceApp", 1).apply { hint = ReceptionistStrings.tr("Business name", "Nazwa firmy", "Nome da empresa", "Nombre de la empresa", "Firmenname", "Nom de l’entreprise", "Bedrijfsnaam", "Nome azienda", "Название компании", "Şirket adı", "会社名", "企业名称", "企業名稱", "Назва компанії") }
        receptionistNameInput = makeInput("Sofia", 1).apply { hint = ReceptionistStrings.tr("Receptionist name", "Imię recepcjonistki", "Nome da rececionista", "Nombre de la recepcionista", "Name der Rezeption", "Nom de la réceptionniste", "Naam receptionist", "Nome receptionist", "Имя администратора", "Resepsiyonist adı", "受付担当者名", "接待员姓名", "接待員姓名", "Ім’я адміністратора") }
        servicesInput = makeInput("", 3).apply {
            hint = ReceptionistStrings.tr("Services, e.g. plumbing, electrical, cleaning", "Usługi, np. hydraulika, elektryka, sprzątanie", "Serviços, por exemplo canalização, eletricidade, limpeza", "Servicios, p. ej., fontanería, electricidad, limpieza", "Leistungen, z. B. Sanitär, Elektro, Reinigung", "Services, p. ex. plomberie, électricité, nettoyage", "Diensten, bijv. loodgieterij, elektra, schoonmaak", "Servizi, ad es. idraulica, elettricità, pulizie", "Услуги, например сантехника, электрика, уборка", "Hizmetler, ör. tesisat, elektrik, temizlik", "サービス（例：配管、電気、清掃）", "服务，例如管道、电气、清洁", "服務，例如水管、電工、清潔", "Послуги, наприклад сантехніка, електрика, прибирання")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        pricingInput = makeInput("", 3).apply {
            hint = ReceptionistStrings.tr("Price list, e.g. Plumbing: R$100; Electrical: R$150", "Cennik, np. Hydraulika: R$100; Elektryka: R$150", "Tabela de preços, ex.: Canalização: R$100; Eletricidade: R$150", "Lista de precios, p. ej., Fontanería: R$100; Electricidad: R$150", "Preisliste, z. B. Sanitär: R$100; Elektro: R$150", "Tarifs, ex. : Plomberie : R$100 ; Électricité : R$150", "Prijslijst, bijv. Loodgieter: R$100; Elektricien: R$150", "Listino prezzi, es. Idraulica: R$100; Elettricità: R$150", "Прайс-лист, например: Сантехника — R$100; Электрика — R$150", "Fiyat listesi, ör. Tesisat: R$100; Elektrik: R$150", "料金表（例：配管 R$100、電気工事 R$150）", "价目表，例如：管道维修 R$100；电气维修 R$150", "價目表，例如：水管維修 R$100；電工服務 R$150", "Прайс-лист, наприклад: Сантехніка — R$100; Електрика — R$150")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        businessNameInput.isEnabled = false
        receptionistNameInput.isEnabled = false
        servicesInput.isEnabled = false
        pricingInput.isEnabled = false
        businessCard.addView(businessNameInput)
        businessCard.addView(receptionistNameInput)
        businessCard.addView(servicesInput)
        businessCard.addView(pricingInput)
        root.addView(businessCard)

        cfgCard.addView(makeLabel("Opóźnienie odbioru przez AI", 15f, true).apply { setPadding(0, dp(12), 0, 0) })
        val delayGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            listOf(10, 15, 20, 1).forEach { seconds ->
                val option = RadioButton(this@ReceptionistSettingsActivity).apply {
                    id = seconds
                    text = if (seconds == 1) ReceptionistStrings.tr("Immediately", "Od razu", "Imediatamente", "De inmediato") else "${seconds}s"
                    isChecked = ReceptionistApi.getRingDelay(this@ReceptionistSettingsActivity) == seconds
                    textSize = 12f
                }
                addView(option, RadioGroup.LayoutParams(0, dp(44), 1f))
            }
            setOnCheckedChangeListener { _, checkedId ->
                if (checkedId > 0) ReceptionistApi.setRingDelay(this@ReceptionistSettingsActivity, checkedId)
            }
        }
        cfgCard.addView(delayGroup)

        cfgCard.addView(makeLabel("Czas trwania wizyty", 15f, true).apply { setPadding(0, dp(12), 0, 0) })
        val durationGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            listOf(30, 45, 60, 90).forEach { minutes ->
                val option = RadioButton(this@ReceptionistSettingsActivity).apply {
                    id = minutes
                    text = "${minutes} ${ReceptionistStrings.tr("min", "min", "min", "min", "Min.", "min", "min", "min", "мин", "dk", "分", "分钟", "分鐘", "хв")}"
                    isChecked = ReceptionistApi.getVisitDuration(this@ReceptionistSettingsActivity) == minutes
                    textSize = 12f
                }
                addView(option, RadioGroup.LayoutParams(0, dp(44), 1f))
            }
            setOnCheckedChangeListener { _, checkedId ->
                if (checkedId > 0) ReceptionistApi.setVisitDuration(this@ReceptionistSettingsActivity, checkedId)
            }
        }
        cfgCard.addView(durationGroup)
        root.addView(cfgCard)

        // 3. Notifications Card
        val notifCard = makeCard()
        notifCard.addView(makeLabel(ReceptionistStrings.tr("Notifications", "Powiadomienia", "Notificações", "Notificaciones", "Benachrichtigungen", "Notifications", "Meldingen", "Notifiche", "Уведомления", "Bildirimler", "通知", "通知", "通知", "Сповіщення"), 15f, true))
        smsSwitch = Switch(this).apply {
            text = ReceptionistStrings.tr("SMS confirmation for the customer", "Potwierdzenie SMS dla klienta", "Confirmação por SMS para o cliente", "Confirmación por SMS para el cliente", "SMS-Bestätigung für den Kunden", "Confirmation SMS pour le client", "Sms-bevestiging voor de klant", "Conferma SMS per il cliente", "SMS-подтверждение для клиента", "Müşteri için SMS onayı", "お客様へのSMS確認", "向客户发送短信确认", "向客戶傳送簡訊確認", "SMS-підтвердження для клієнта")
            isChecked = ReceptionistApi.isSmsEnabled(this@ReceptionistSettingsActivity)
            setPadding(0, dp(8), 0, dp(8))
        }
        waConsentSwitch = Switch(this).apply {
            text = ReceptionistStrings.tr(
                "Enable WhatsApp for your business",
                "Włącz obsługę WhatsApp w swojej firmie",
                "Ativar o WhatsApp para a sua empresa",
                "Activar WhatsApp para tu empresa",
                "WhatsApp für Ihr Unternehmen aktivieren",
                "Activer WhatsApp pour votre entreprise",
                "WhatsApp inschakelen voor uw bedrijf",
                "Attiva WhatsApp per la tua azienda",
                "Включить WhatsApp для вашей компании",
                "İşletmeniz için WhatsApp'ı etkinleştirin",
                "ビジネスでWhatsAppを有効にする",
                "为您的企业启用 WhatsApp",
                "為您的企業啟用 WhatsApp",
                "Увімкнути WhatsApp для вашого бізнесу"
            )
            isChecked = ReceptionistApi.isWhatsappConsentGiven(this@ReceptionistSettingsActivity)
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, checked ->
                ReceptionistApi.setWhatsappConsentGiven(this@ReceptionistSettingsActivity, checked)
                if (!checked) waSwitch.isChecked = false
                waSwitch.isEnabled = checked
            }
        }
        notifCard.addView(waConsentSwitch)
        notifCard.addView(makeLabel(
            ReceptionistStrings.tr(
                "This setting does not replace each customer's own opt-in. Send only to recipients who separately consented.",
                "To ustawienie nie zastępuje indywidualnej zgody klienta. Wysyłaj wiadomości tylko do odbiorców, którzy osobno wyrazili zgodę.",
                "Esta opção não substitui o consentimento individual do cliente. Envie apenas para destinatários que consentiram separadamente.",
                "Esta opción no sustituye el consentimiento individual del cliente. Envía solo a destinatarios que hayan consentido por separado.",
                "Diese Einstellung ersetzt nicht die individuelle Zustimmung des Kunden. Senden Sie nur an Empfänger mit separater Einwilligung.",
                "Ce réglage ne remplace pas le consentement individuel du client. Envoyez uniquement aux destinataires ayant donné leur accord séparément.",
                "Deze instelling vervangt niet de afzonderlijke toestemming van de klant. Verstuur alleen naar ontvangers die apart toestemming hebben gegeven.",
                "Questa impostazione non sostituisce il consenso individuale del cliente. Invia solo a destinatari che hanno acconsentito separatamente.",
                "Эта настройка не заменяет отдельное согласие клиента. Отправляйте сообщения только получателям, давшим отдельное согласие.",
                "Bu ayar müşterinin ayrı onayının yerini tutmaz. Yalnızca ayrıca onay veren alıcılara gönderin.",
                "この設定はお客様個人の同意に代わるものではありません。個別に同意した受信者にのみ送信してください。",
                "此设置不能替代每位客户的单独同意。仅向已单独同意的接收者发送。",
                "此設定不能取代每位客戶的個別同意。僅向已個別同意的接收者傳送。",
                "Це налаштування не замінює окрему згоду клієнта. Надсилайте лише тим, хто окремо погодився。"
            ), 12f, false, "#6B7280"
        ))
        waSwitch = Switch(this).apply {
            text = ReceptionistStrings.tr("WhatsApp summaries", "Podsumowania WhatsApp", "Resumos por WhatsApp", "Resúmenes de WhatsApp", "WhatsApp-Zusammenfassungen", "Résumés WhatsApp", "WhatsApp-samenvattingen", "Riepiloghi WhatsApp", "Сводки WhatsApp", "WhatsApp özetleri", "WhatsApp の要約", "WhatsApp 摘要", "WhatsApp 摘要", "Підсумки WhatsApp")
            isChecked = ReceptionistApi.isWhatsappEnabled(this@ReceptionistSettingsActivity)
            isEnabled = ReceptionistApi.isWhatsappConsentGiven(this@ReceptionistSettingsActivity)
            setPadding(0, dp(8), 0, dp(8))
        }
        pushSwitch = Switch(this).apply {
            text = ReceptionistStrings.tr("Push notifications", "Powiadomienia push", "Notificações push", "Notificaciones push", "Push-Benachrichtigungen", "Notifications push", "Pushmeldingen", "Notifiche push", "Push-уведомления", "Anlık bildirimler", "プッシュ通知", "推送通知", "推播通知", "Push-сповіщення")
            isChecked = ReceptionistApi.isPushEnabled(this@ReceptionistSettingsActivity)
            setPadding(0, dp(8), 0, dp(8))
        }
        notifCard.addView(smsSwitch)
        notifCard.addView(waSwitch)
        notifCard.addView(pushSwitch)
        root.addView(notifCard)

        // 4. Receptionist language selection (same eight language set as iOS).
        val languageCard = makeCard()
        languageCard.addView(makeLabel("Języki Recepcjonistki", 15f, true))
        languageCard.addView(makeLabel("Wybierz języki, w których AI może rozmawiać z klientami.", 12f, false, "#6B7280"))
        ReceptionistApi.supportedLanguages.forEach { language ->
            val toggle = Switch(this).apply {
                text = language.label
                isChecked = selectedLanguages.contains(language.code)
                setPadding(0, dp(4), 0, dp(4))
                setOnCheckedChangeListener { _, checked ->
                    if (!syncingLanguages) {
                        if (checked) selectedLanguages.add(language.code) else selectedLanguages.remove(language.code)
                    }
                }
            }
            languageSwitches[language.code] = toggle
            languageCard.addView(toggle)
        }
        root.addView(languageCard)

        // 5. Google Calendar integration (shared OAuth endpoint with iOS).
        val calendarCard = makeCard()
        calendarCard.addView(makeLabel("Google Calendar", 15f, true))
        calendarCard.addView(makeLabel(
            "Connect the calendar used for AI Receptionist appointment booking.",
            12f, false, "#6B7280"
        ).apply { setPadding(0, dp(4), 0, dp(8)) })
        var updatingCalendarMode = false
        val automaticBooking = Switch(this).apply {
            text = ReceptionistStrings.tr("Automatic appointment booking", "Automatyczna rezerwacja wizyt", "Marcação automática de consultas", "Reserva automática de citas", "Automatische Terminbuchung", "Réservation automatique de rendez-vous", "Automatisch afspraken boeken", "Prenotazione automatica degli appuntamenti", "Автоматическое бронирование встреч", "Otomatik randevu rezervasyonu", "予約の自動登録", "自动预约", "自動預約", "Автоматичне бронювання зустрічей")
            isChecked = ReceptionistApi.getMode(this@ReceptionistSettingsActivity) == "calendar"
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { control, enabled ->
                if (updatingCalendarMode) return@setOnCheckedChangeListener
                control.isEnabled = false
                scope.launch {
                    try {
                        if (enabled) {
                            val usage = ReceptionistApi.getUsage(this@ReceptionistSettingsActivity)
                            if (!usage.allowed || usage.plan.isNullOrBlank() || usage.plan == "free") {
                                updatingCalendarMode = true
                                control.isChecked = false
                                updatingCalendarMode = false
                                Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("AI Receptionist requires an active paid subscription."), Toast.LENGTH_LONG).show()
                                return@launch
                            }
                        }
                        val newMode = if (enabled) "calendar" else "auto"
                        val updatedConfig = ReceptionistApi.buildConfigFromPrefs(this@ReceptionistSettingsActivity).copy(
                            mode = newMode,
                            bookingEnabled = enabled
                        )
                        ReceptionistApi.saveConfig(this@ReceptionistSettingsActivity, updatedConfig)
                        // Commit the local mode only after the backend confirms the config update.
                        ReceptionistApi.setMode(this@ReceptionistSettingsActivity, newMode)
                    } catch (e: Exception) {
                        updatingCalendarMode = true
                        control.isChecked = !enabled
                        updatingCalendarMode = false
                        Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Calendar error: ") + e.message, Toast.LENGTH_LONG).show()
                    } finally {
                        control.isEnabled = true
                    }
                }
            }
        }
        calendarCard.addView(automaticBooking)
        calendarCard.addView(makeLabel(
            if (ReceptionistApi.isGoogleCalendarConnected(this)) "Status: połączono z Google Calendar" else "Status: kalendarz niepołączony",
            12f, false, if (ReceptionistApi.isGoogleCalendarConnected(this)) "#1D4ED8" else "#6B7280"
        ))
        calendarCard.addView(makeButton("Connect Google Calendar", "#EFF6FF", "#1D4ED8") {
            scope.launch {
                try {
                    ReceptionistApi.provisionTenantIfNeeded(this@ReceptionistSettingsActivity)
                    val authUrl = ReceptionistApi.googleCalendarAuthUrl(this@ReceptionistSettingsActivity)
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(authUrl)))
                } catch (e: Exception) {
                    Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Google Calendar error: ") + e.message, Toast.LENGTH_LONG).show()
                }
            }
        })
        root.addView(calendarCard)

        // Native device-calendar sync mirrors the iOS EventKit integration.
        val deviceCalendarCard = makeCard()
        deviceCalendarCard.addView(makeLabel(ReceptionistStrings.tr("Phone calendar synchronization", "Synchronizacja z kalendarzem telefonu", "Sincronização com o calendário do telemóvel", "Sincronización con el calendario del teléfono", "Synchronisierung mit dem Telefonkalender", "Synchronisation avec le calendrier du téléphone", "Synchronisatie met de telefoonagenda", "Sincronizzazione con il calendario del telefono", "Синхронизация с календарём телефона", "Telefon takvimi senkronizasyonu", "スマートフォンのカレンダーと同期", "与手机日历同步", "與手機行事曆同步", "Синхронізація з календарем телефону"), 15f, true))
        deviceCalendarCard.addView(makeLabel(
            ReceptionistStrings.text("Add confirmed AI Receptionist appointments to the device's default calendar (Google, Outlook or another)."),
            12f, false, "#6B7280"
        ).apply { setPadding(0, dp(4), 0, dp(8)) })
        if (ReceptionistApi.isDeviceCalendarSyncEnabled(this) && !ReceptionistCalendarSync.hasPermissions(this)) {
            ReceptionistApi.setDeviceCalendarSyncEnabled(this, false)
        }
        deviceCalendarSwitch = Switch(this).apply {
            text = ReceptionistStrings.tr("Automatically sync new appointments", "Synchronizuj nowe wizyty automatycznie", "Sincronizar automaticamente novas marcações", "Sincronizar automáticamente las nuevas citas", "Neue Termine automatisch synchronisieren", "Synchroniser automatiquement les nouveaux rendez-vous", "Nieuwe afspraken automatisch synchroniseren", "Sincronizza automaticamente i nuovi appuntamenti", "Автоматически синхронизировать новые встречи", "Yeni randevuları otomatik senkronize et", "新しい予約を自動同期", "自动同步新预约", "自動同步新預約", "Автоматично синхронізувати нові зустрічі")
            isChecked = ReceptionistApi.isDeviceCalendarSyncEnabled(this@ReceptionistSettingsActivity)
            setOnCheckedChangeListener { control, enabled ->
                if (!control.isEnabled) return@setOnCheckedChangeListener
                if (enabled && !ReceptionistCalendarSync.hasPermissions(this@ReceptionistSettingsActivity)) {
                    control.isChecked = false
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
                        deviceCalendarPermissionRequest
                    )
                } else {
                    ReceptionistApi.setDeviceCalendarSyncEnabled(this@ReceptionistSettingsActivity, enabled)
                }
            }
        }
        deviceCalendarCard.addView(deviceCalendarSwitch)
        root.addView(deviceCalendarCard)

        // 5. Save Button — disabled until the existing server profile has loaded.
        saveSettingsButton = makeButton("Zapisz ustawienia", "#2563EB", "#FFFFFF") { saveSettings() }
        saveSettingsButton.isEnabled = false
        saveSettingsButton.alpha = 0.55f
        root.addView(saveSettingsButton)
        setInteractiveControlsEnabled(root, false)

        // Load existing business profile only after every field and the save control exist.
        scope.launch {
            try {
                val tenant = ReceptionistApi.provisionTenantIfNeeded(this@ReceptionistSettingsActivity)
                tenant.config?.let { cfg ->
                    businessNameInput.setText(cfg.businessName)
                    receptionistNameInput.setText(cfg.receptionistName)
                    businessPhoneInput.setText(cfg.businessPhoneNumber.orEmpty())
                    servicesInput.setText(cfg.servicesText.orEmpty())
                    pricingInput.setText(cfg.pricingText.orEmpty())
                    // The weekly editor must reflect the current tenant's server
                    // hours, not stale device-local defaults from another account.
                    loadWeeklySchedule(cfg.hoursText)
                    val remoteLanguages = cfg.acceptedLanguages.orEmpty()
                        .split(",", ";").map { it.trim().lowercase() }.filter { it.isNotBlank() }
                    if (remoteLanguages.isNotEmpty()) {
                        selectedLanguages.clear()
                        selectedLanguages.addAll(remoteLanguages)
                        syncingLanguages = true
                        languageSwitches.forEach { (code, toggle) -> toggle.isChecked = selectedLanguages.contains(code) }
                        syncingLanguages = false
                    }
                }
                // Provisioning applies server values to local preferences; mirror them into every control
                // before enabling edits so Save cannot replace remote settings with UI defaults.
                greetingInput.setText(ReceptionistApi.getGreeting(this@ReceptionistSettingsActivity))
                hoursInput.setText(ReceptionistApi.getWorkHours(this@ReceptionistSettingsActivity))
                transferInput.setText(ReceptionistApi.getTransferPhone(this@ReceptionistSettingsActivity))
                smsSwitch.isChecked = ReceptionistApi.isSmsEnabled(this@ReceptionistSettingsActivity)
                waConsentSwitch.isChecked = ReceptionistApi.isWhatsappConsentGiven(this@ReceptionistSettingsActivity)
                waSwitch.isChecked = ReceptionistApi.isWhatsappEnabled(this@ReceptionistSettingsActivity)
                waSwitch.isEnabled = waConsentSwitch.isChecked
                pushSwitch.isChecked = ReceptionistApi.isPushEnabled(this@ReceptionistSettingsActivity)
                selectedVoice = ReceptionistApi.getVoiceName(this@ReceptionistSettingsActivity)
                runCatching { ReceptionistApi.listVoices(this@ReceptionistSettingsActivity) }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { remote ->
                        availableVoices = remote.map { ReceptionistApi.VoiceChoice(it.id, it.name) }
                    }
                rebuildVoiceButtons()
                delayGroup.check(ReceptionistApi.getRingDelay(this@ReceptionistSettingsActivity).takeIf { it in listOf(10, 15, 20, 1) } ?: 15)
                durationGroup.check(ReceptionistApi.getVisitDuration(this@ReceptionistSettingsActivity).takeIf { it in listOf(30, 45, 60, 90) } ?: 60)
                updatingCalendarMode = true
                automaticBooking.isChecked = ReceptionistApi.getMode(this@ReceptionistSettingsActivity) == "calendar"
                updatingCalendarMode = false
                businessProfileLoaded = true
                setInteractiveControlsEnabled(root, true)
                // Re-apply the consent gate after enabling the whole settings tree.
                waSwitch.isEnabled = waConsentSwitch.isChecked
                saveSettingsButton.isEnabled = true
                saveSettingsButton.alpha = 1f
            } catch (e: Exception) {
                Toast.makeText(
                    this@ReceptionistSettingsActivity,
                    "Nie udało się pobrać aktualnych ustawień firmy. Zapis jest zablokowany, aby nie nadpisać danych.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    @Deprecated("Use the Activity Result API")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != deviceCalendarPermissionRequest) return
        val granted = ReceptionistCalendarSync.hasPermissions(this)
        deviceCalendarSwitch?.isChecked = granted
        ReceptionistApi.setDeviceCalendarSyncEnabled(this, granted)
        Toast.makeText(
            this,
            if (granted) "Synchronizacja z kalendarzem telefonu włączona." else "Brak uprawnień do kalendarza — synchronizacja wyłączona.",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun loadWeeklySchedule(serverHours: String? = null) {
        weeklySchedule.clear()
        weeklyScheduleNeedsManualReview = false

        // Prefer the current tenant's server value. Never let a local schedule
        // from a previous tenant silently replace the server's business hours.
        if (!serverHours.isNullOrBlank()) {
            if (parseServerWeeklySchedule(serverHours)) {
                persistWeeklySchedule()
                return
            }
            weeklyScheduleNeedsManualReview = true
            repeat(7) { weeklySchedule.add(WorkingDay(false, 9, 0, 18, 0)) }
            return
        }

        val raw = getSharedPreferences("serviceapp_receptionist_prefs", MODE_PRIVATE)
            .getString("working_schedule_json", null)
        if (!raw.isNullOrBlank()) {
            try {
                val json = JSONArray(raw)
                for (i in 0 until json.length()) {
                    val day = json.getJSONObject(i)
                    weeklySchedule.add(
                        WorkingDay(
                            day.optBoolean("enabled", i in 0..4),
                            day.optInt("startHour", 9).coerceIn(0, 23),
                            day.optInt("startMinute", 0).coerceIn(0, 59),
                            day.optInt("endHour", 18).coerceIn(0, 23),
                            day.optInt("endMinute", 0).coerceIn(0, 59)
                        )
                    )
                }
            } catch (_: Exception) {
                weeklySchedule.clear()
            }
        }
        if (weeklySchedule.size != 7) {
            weeklySchedule.clear()
            repeat(7) { index ->
                weeklySchedule.add(WorkingDay(index in 0..4, 9, 0, 18, 0))
            }
        }
    }

    private fun parseServerWeeklySchedule(raw: String): Boolean {
        val normalized = raw.trim()
        if (normalized.equals("Closed all week", ignoreCase = true) ||
            normalized.equals("closed", ignoreCase = true)) {
            repeat(7) { weeklySchedule.add(WorkingDay(false, 9, 0, 18, 0)) }
            return true
        }

        val parsed = MutableList(7) { WorkingDay(false, 9, 0, 18, 0) }
        val assignedDays = mutableSetOf<Int>()
        val dayIndexes = mapOf(
            "mon" to 0, "pon" to 0, "monday" to 0,
            "tue" to 1, "wt" to 1, "tuesday" to 1,
            "wed" to 2, "śr" to 2, "sr" to 2, "wednesday" to 2,
            "thu" to 3, "czw" to 3, "thursday" to 3,
            "fri" to 4, "pt" to 4, "friday" to 4,
            "sat" to 5, "sob" to 5, "saturday" to 5,
            "sun" to 6, "niedz" to 6, "sunday" to 6
        )
        val dayToken = "(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun|Pon|Wt|Śr|Sr|Czw|Pt|Sob|Niedz)"
        val dayExpression = "$dayToken(?:\\s*-\\s*$dayToken)?(?:\\s*,\\s*$dayToken(?:\\s*-\\s*$dayToken)?)*"
        val pattern = Regex(
            "(?i)($dayExpression)\\s+(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})"
        )
        val matches = pattern.findAll(normalized).toList()
        if (matches.isEmpty()) return false

        // Do not accept a partial match: silently dropping a second shift
        // (for example "Mon 09:00-12:00, 13:00-17:00") could overwrite
        // the real server schedule when the weekly editor is saved.
        var consumedUntil = 0
        for (match in matches) {
            val gap = normalized.substring(consumedUntil, match.range.first)
            if (gap.any { !it.isWhitespace() && it !in ",;|" }) return false
            val startHour = match.groupValues[2].toIntOrNull()?.takeIf { it in 0..23 } ?: return false
            val startMinute = match.groupValues[3].toIntOrNull()?.takeIf { it in 0..59 } ?: return false
            val endHour = match.groupValues[4].toIntOrNull()?.takeIf { it in 0..23 } ?: return false
            val endMinute = match.groupValues[5].toIntOrNull()?.takeIf { it in 0..59 } ?: return false
            if (endHour * 60 + endMinute <= startHour * 60 + startMinute) return false

            val daySegments = match.groupValues[1].split(",")
            for (segment in daySegments) {
                val range = segment.trim().split(Regex("\\s*-\\s*"))
                val first = dayIndexes[range.firstOrNull()?.lowercase(java.util.Locale.ROOT)] ?: return false
                val last = if (range.size < 2) first
                    else dayIndexes[range[1].lowercase(java.util.Locale.ROOT)] ?: return false
                var day = first
                while (true) {
                    // The editor supports one interval per weekday only.
                    if (!assignedDays.add(day)) return false
                    parsed[day] = WorkingDay(true, startHour, startMinute, endHour, endMinute)
                    if (day == last) break
                    day = (day + 1) % 7
                }
            }
            consumedUntil = match.range.last + 1
        }
        val trailing = normalized.substring(consumedUntil)
        if (trailing.any { !it.isWhitespace() && it !in ",;|" }) return false
        weeklySchedule.addAll(parsed)
        return true
    }

    private fun persistWeeklySchedule() {
        val json = JSONArray()
        weeklySchedule.forEach { day ->
            json.put(JSONObject().apply {
                put("enabled", day.enabled)
                put("startHour", day.startHour)
                put("startMinute", day.startMinute)
                put("endHour", day.endHour)
                put("endMinute", day.endMinute)
            })
        }
        getSharedPreferences("serviceapp_receptionist_prefs", MODE_PRIVATE)
            .edit().putString("working_schedule_json", json.toString()).apply()
    }

    private fun formatWeeklySchedule(): String {
        val open = weeklySchedule.mapIndexedNotNull { index, day ->
            if (day.enabled) Triple(index, day.startHour * 60 + day.startMinute, day.endHour * 60 + day.endMinute) else null
        }
        if (open.isEmpty()) return "Closed all week"
        val first = open.first()
        val sameHours = open.all { it.second == first.second && it.third == first.third }
        val time = "%02d:%02d-%02d:%02d".format(
            first.second / 60, first.second % 60, first.third / 60, first.third % 60
        )
        if (sameHours && open.map { it.first } == listOf(0, 1, 2, 3, 4)) return "Mon-Fri $time"
        if (sameHours) return open.joinToString(", ") { dayNames[it.first] } + " $time"
        return open.joinToString(", ") { item ->
            val start = "%02d:%02d".format(item.second / 60, item.second % 60)
            val end = "%02d:%02d".format(item.third / 60, item.third % 60)
            "${dayNames[item.first]} $start-$end"
        }
    }

    private fun showWeeklyScheduleDialog() {
        if (weeklyScheduleNeedsManualReview) {
            Toast.makeText(
                this,
                "Serwer ma niestandardowy zapis godzin pracy. Edytuj pole „Godziny pracy” bezpośrednio, aby nie nadpisać grafiku.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        scroll.addView(content)
        weeklySchedule.forEachIndexed { index, day ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val enabled = CheckBox(this).apply {
                text = dayNames[index]
                isChecked = day.enabled
            }
            val times = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            var startButton: Button? = null
            var endButton: Button? = null
            val start = makeButton("%02d:%02d".format(day.startHour, day.startMinute), "#EFF6FF", "#1D4ED8") {
                TimePickerDialog(this@ReceptionistSettingsActivity, { _, hour, minute ->
                    day.startHour = hour
                    day.startMinute = minute
                    startButton?.text = "%02d:%02d".format(hour, minute)
                }, day.startHour, day.startMinute, true).show()
            }.also { startButton = it }
            val end = makeButton("%02d:%02d".format(day.endHour, day.endMinute), "#EFF6FF", "#1D4ED8") {
                TimePickerDialog(this@ReceptionistSettingsActivity, { _, hour, minute ->
                    day.endHour = hour
                    day.endMinute = minute
                    endButton?.text = "%02d:%02d".format(hour, minute)
                }, day.endHour, day.endMinute, true).show()
            }.also { endButton = it }
            fun updateEnabled() {
                day.enabled = enabled.isChecked
                times.isEnabled = day.enabled
                start.isEnabled = day.enabled
                end.isEnabled = day.enabled
                start.alpha = if (day.enabled) 1f else 0.45f
                end.alpha = if (day.enabled) 1f else 0.45f
            }
            enabled.setOnCheckedChangeListener { _, _ -> updateEnabled() }
            times.addView(start, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) })
            times.addView(end, LinearLayout.LayoutParams(0, dp(44), 1f))
            row.addView(enabled)
            row.addView(times)
            content.addView(row)
            updateEnabled()
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(ReceptionistStrings.text("Weekly working hours"))
            .setMessage(ReceptionistStrings.text("Choose working days and set start and end times."))
            .setView(scroll)
            .setNegativeButton("Anuluj", null)
            .setPositiveButton("Zapisz", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                weeklySchedule.forEach { day ->
                    if (day.enabled && day.endHour * 60 + day.endMinute <= day.startHour * 60 + day.startMinute) {
                        Toast.makeText(this, ReceptionistStrings.text("End time must be later than start time."), Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                }
                persistWeeklySchedule()
                hoursInput.setText(formatWeeklySchedule())
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun rebuildVoiceButtons() {
        voiceButtonsContainer.removeAllViews()
        availableVoices.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { voice ->
                val isSel = voice.id == selectedVoice
                val btn = Button(this).apply {
                    text = voice.label
                    isAllCaps = false
                    textSize = 12f
                    setTextColor(if (isSel) Color.WHITE else Color.parseColor("#374151"))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(if (isSel) "#2563EB" else "#EFF6FF"))
                        cornerRadius = dp(10).toFloat()
                    }
                    setOnClickListener {
                        selectedVoice = voice.id
                        ReceptionistApi.setVoiceName(this@ReceptionistSettingsActivity, voice.id)
                        rebuildVoiceButtons()
                    }
                }
                row.addView(btn, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            voiceButtonsContainer.addView(row)
        }
    }

    private fun playGeminiVoicePreview() {
        previewBtn.isEnabled = false
        previewBtn.text = ReceptionistStrings.tr("Generating Gemini voice…", "Generowanie głosu Gemini...", "A gerar a voz Gemini…", "Generando voz de Gemini…", "Gemini-Stimme wird erstellt…", "Génération de la voix Gemini…", "Gemini-stem wordt gegenereerd…", "Generazione della voce Gemini…", "Создание голоса Gemini…", "Gemini sesi oluşturuluyor…", "Gemini音声を生成中…", "正在生成 Gemini 语音…", "正在產生 Gemini 語音…", "Створення голосу Gemini…")
        val text = greetingInput.text.toString().trim()
            .ifBlank { ReceptionistApi.standardGreeting(this) }
        val lang = ReceptionistApi.buildConfigFromPrefs(this).voiceLanguage ?: "pt-BR"

        scope.launch {
            try {
                ReceptionistApi.provisionTenantIfNeeded(this@ReceptionistSettingsActivity)
                val wavBytes = ReceptionistApi.fetchVoicePreviewWav(this@ReceptionistSettingsActivity, selectedVoice, lang, text)
                val tmp = File(cacheDir, "gemini_preview.wav")
                tmp.writeBytes(wavBytes)
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(tmp.absolutePath)
                    prepare()
                    start()
                }
            } catch (e: Exception) {
                Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Voice preview error: ") + e.message, Toast.LENGTH_LONG).show()
            } finally {
                previewBtn.isEnabled = true
                previewBtn.text = ReceptionistStrings.tr("🔊 Preview natural Gemini voice", "🔊 Odsłuchaj naturalny głos Gemini", "🔊 Pré-visualizar a voz natural Gemini", "🔊 Escuchar voz natural de Gemini", "🔊 Natürliche Gemini-Stimme anhören", "🔊 Écouter la voix naturelle Gemini", "🔊 Natuurlijke Gemini-stem beluisteren", "🔊 Ascolta la voce naturale Gemini", "🔊 Прослушать естественный голос Gemini", "🔊 Doğal Gemini sesini dinle", "🔊 Geminiの自然な音声を試聴", "🔊 试听 Gemini 自然语音", "🔊 試聽 Gemini 自然語音", "🔊 Прослухати природний голос Gemini")
            }
        }
    }

    private fun setInteractiveControlsEnabled(view: View, enabled: Boolean) {
        if (view.isClickable || view.isFocusable) view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                setInteractiveControlsEnabled(view.getChildAt(index), enabled)
            }
        }
    }

    private fun saveSettings() {
        if (!businessProfileLoaded) {
            Toast.makeText(this, ReceptionistStrings.text("Wait for the business profile to load before saving."), Toast.LENGTH_LONG).show()
            return
        }
        if (selectedLanguages.isEmpty()) {
            Toast.makeText(this, ReceptionistStrings.text("Select at least one language."), Toast.LENGTH_LONG).show()
            return
        }
        ReceptionistApi.setAcceptedLanguages(this, selectedLanguages.joinToString(","))
        ReceptionistApi.setVoiceName(this, selectedVoice)
        ReceptionistApi.setGreeting(this, greetingInput.text.toString().trim())
        ReceptionistApi.setWorkHours(this, hoursInput.text.toString().trim())
        ReceptionistApi.setTransferPhone(this, transferInput.text.toString().trim())
        ReceptionistApi.setSmsEnabled(this, smsSwitch.isChecked)
        ReceptionistApi.setWhatsappConsentGiven(this, waConsentSwitch.isChecked)
        ReceptionistApi.setWhatsappEnabled(this, waSwitch.isChecked && waConsentSwitch.isChecked)
        ReceptionistApi.setPushEnabled(this, pushSwitch.isChecked)

        val editedConfig = ReceptionistApi.buildConfigFromPrefs(this).copy(
            businessName = businessNameInput.text.toString().trim().ifBlank { "ServiceApp" },
            receptionistName = receptionistNameInput.text.toString().trim().ifBlank { "Sofia" },
            servicesText = servicesInput.text.toString().trim().ifBlank { null },
            pricingText = pricingInput.text.toString().trim().ifBlank { null },
            businessPhoneNumber = businessPhoneInput.text.toString().trim().ifBlank { null }
        )
        scope.launch {
            try {
                // Snapshot the user's edits before provisioning can re-apply server defaults.
                ReceptionistApi.provisionTenantIfNeeded(this@ReceptionistSettingsActivity)
                ReceptionistApi.saveConfig(this@ReceptionistSettingsActivity, editedConfig)
                Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Settings saved to server."), Toast.LENGTH_SHORT).show()
                finish()
            } catch (e: Exception) {
                Toast.makeText(this@ReceptionistSettingsActivity, ReceptionistStrings.text("Saved locally (server: ") + e.message + ")", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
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

    private fun makeLabel(text: String, sizeSp: Float, bold: Boolean, colorHex: String = "#111827"): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun makeInput(initial: String, lines: Int): EditText = EditText(this).apply {
        setText(initial)
        minLines = lines
        textSize = 14f
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#F9FAFB"))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor("#D1D5DB"))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun makeButton(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): Button =
        Button(this).apply {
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

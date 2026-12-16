package pl.mobilemanagement.izarzadca.receptionist

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Unified Android client for the ServiceApp AI Receptionist backend hosted inside the
 * existing Elastic Beanstalk WebService (1:1 parity with iOS ReceptionistAPI.swift).
 */
object ReceptionistApi {

    private const val PREFS_NAME = "serviceapp_receptionist_prefs"
    private const val KEY_TENANT_ID = "tenant_id"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_FORWARDING_NUMBER = "forwarding_number"
    private const val KEY_VOICE_NAME = "voice_name"
    private const val KEY_MODE = "mode"
    private const val KEY_GREETING = "greeting"
    private const val KEY_HOURS = "hours"
    private const val KEY_TRANSFER_PHONE = "transfer_phone"
    private const val KEY_RING_DELAY = "ring_delay"
    private const val KEY_VISIT_DURATION = "visit_duration"
    private const val KEY_SMS_CONFIRM = "sms_confirm"
    private const val KEY_WHATSAPP = "whatsapp"
    private const val KEY_PUSH = "push"
    private const val KEY_LANGUAGES = "languages"
    private const val KEY_LANGUAGES_EXPLICIT = "languages_explicit"
    private const val KEY_DEMO_PURGED = "demo_purged"
    private const val KEY_CACHED_USAGE = "cached_usage_json"

    const val PRODUCTION_BASE_URL = "https://api-mobile-eu.propertiesplatform.com"
    private const val APP_API_KEY = "058b1cda-9f08-400b-9da7-dda747e91cd0"

    private val gson = Gson()
    private val jsonMediaType: MediaType = "application/json; charset=utf-8".toMediaType()
    private fun jsonBody(json: String): RequestBody = json.toRequestBody(jsonMediaType)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    /** HTTP failure with status code; network/offline failures stay plain IOException. */
    class HttpException(val code: Int, message: String = "HTTP $code") : IOException(message)

    /**
     * Login access token (Account/Token), stored by TokenDataSource in the
     * "izarzadca_preference" prefs under "token". Sent as Authorization:
     * Bearer on provision/recovery only: backend161 returns an existing
     * tenant only to its owner, proven by the authenticated identity (or
     * the tenant x-api-key), never by a guessed user_id alone.
     */
    private fun loginToken(context: Context): String? {
        val raw = context.applicationContext
            .getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE)
            .getString("token", null)?.trim()
        return raw?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotBlank() }
    }

    /** One retry on timeout (connect/read/write); other failures propagate. */
    private fun executeWithTimeoutRetryOnce(req: Request): Response =
        try {
            httpClient.newCall(req).execute()
        } catch (_: SocketTimeoutException) {
            httpClient.newCall(req).execute()
        }

    /** Real server error (status + body snippet), not a generic offline error. */
    private fun httpError(resp: Response): HttpException {
        val body = try {
            resp.body?.string()?.trim()?.take(200)
        } catch (_: Exception) {
            null
        }
        return HttpException(
            resp.code,
            if (body.isNullOrBlank()) "HTTP ${resp.code}" else "HTTP ${resp.code}: $body"
        )
    }

    /**
     * Tenant-authed request (parity with iOS ReceptionistAPI.request):
     * timeout retried once; on HTTP 401 only (tenant unknown server-side)
     * unlink, re-provision/recover with the login Bearer token, and retry
     * the original request once against the recovered tenant. Offline/5xx
     * keep the link (and subscription) and surface as-is.
     */
    private suspend fun authedExecute(
        context: Context,
        allowStaleRecovery: Boolean = true,
        build: (tenantId: String) -> Request
    ): Response {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val resp = executeWithTimeoutRetryOnce(build(tid))
        if (resp.code != 401 || !allowStaleRecovery) return resp
        resp.close()
        clearTenantLink(context)
        provisionTenantIfNeeded(context)
        val newTid = getTenantId(context) ?: throw IOException("Tenant not linked")
        return executeWithTimeoutRetryOnce(build(newTid))
    }

    val curatedVoices = listOf(
        VoiceChoice("Aoede", "Sofia (Warm)"),
        VoiceChoice("Kore", "Clara (Pro)"),
        VoiceChoice("Leda", "Elena (Friendly)"),
        VoiceChoice("Zephyr", "Maya (Calm)"),
        VoiceChoice("Puck", "Lucas (Upbeat)"),
        VoiceChoice("Charon", "Mateo (Deep)"),
        VoiceChoice("Fenrir", "Rafael (Steady)")
    )

    data class VoiceChoice(val id: String, val label: String)

    data class ReceptionistConfig(
        @SerializedName("business_name") var businessName: String = "ServiceApp",
        @SerializedName("receptionist_name") var receptionistName: String = "Sofia",
        @SerializedName("greeting_style") var greetingStyle: String = "company",
        @SerializedName("greeting_text") var greetingText: String? = null,
        @SerializedName("owner_name") var ownerName: String? = null,
        @SerializedName("services_text") var servicesText: String? = null,
        @SerializedName("pricing_text") var pricingText: String? = null,
        @SerializedName("hours_text") var hoursText: String? = null,
        @SerializedName("facts_text") var factsText: String? = null,
        @SerializedName("transfer_number") var transferNumber: String? = null,
        @SerializedName("booking_enabled") var bookingEnabled: Boolean = true,
        @SerializedName("voice_name") var voiceName: String? = "Aoede",
        @SerializedName("voice_language") var voiceLanguage: String? = voiceLanguageFor(defaultLanguagesForCountry(deviceCountry()).first()),
        @SerializedName("speaking_style") var speakingStyle: String? = "warm_natural",
        @SerializedName("mode") var mode: String? = "manual",
        @SerializedName("ring_delay_seconds") var ringDelaySeconds: Int? = 15,
        @SerializedName("visit_duration_minutes") var visitDurationMinutes: Int? = 60,
        @SerializedName("accepted_languages") var acceptedLanguages: String? = defaultLanguagesForCountry(deviceCountry()).joinToString(","),
        @SerializedName("sms_confirmation") var smsConfirmation: Boolean? = true,
        @SerializedName("whatsapp_summaries") var whatsappSummaries: Boolean? = true,
        @SerializedName("push_notifications") var pushNotifications: Boolean? = true
    )

    data class PhoneNumber(
        val id: String = "",
        @SerializedName("phone_number") val phoneNumber: String = "",
        val country: String = "",
        val status: String = ""
    )

    data class TenantInfo(
        val id: String = "",
        @SerializedName("api_key") val apiKey: String? = null,
        val config: ReceptionistConfig? = null,
        val phones: List<PhoneNumber> = emptyList()
    )

    data class TranscriptLine(
        val speaker: String? = null,
        val role: String? = null,
        val text: String = ""
    )

    data class CallRecord(
        val id: String = "",
        val name: String = "",
        val service: String = "",
        val time: String = "",
        val dateLabel: String = "",
        var status: String = "answered",
        val phone: String? = null,
        val duration: String? = null,
        val summary: String? = null,
        @SerializedName("calendar_note") val calendarNote: String? = null,
        @SerializedName("recording_url") val recordingUrl: String? = null,
        val transcript: List<TranscriptLine>? = null
    )

    data class BookingRecord(
        val id: String = "",
        @SerializedName("caller_name") val callerName: String = "",
        @SerializedName("caller_phone") val callerPhone: String = "",
        @SerializedName("caller_email") val callerEmail: String? = null,
        @SerializedName("starts_at") val startsAt: String = "",
        val mode: String = "ai_phone",
        val status: String = "confirmed",
        val notes: String? = null
    )

    data class ForwardingPayload(
        @SerializedName("forwarding_number") val forwardingNumber: String = "",
        @SerializedName("code_when_no_answer") val codeWhenNoAnswer: String = "",
        @SerializedName("code_always") val codeAlways: String = "",
        @SerializedName("disable_code") val disableCode: String = "##002#"
    )

    /**
     * One monthly subscription tier as returned by GET /api/billing/plans?country=XX.
     * Field aliases cover the backend contract variants: region/country,
     * amount_minor (Stripe minor units, preferred) or amount (major units),
     * stripe_price_id / price_id / priceId, and the region's languages.
     * Minutes/price always come from the backend (100/300/800 tiers).
     */
    data class Plan(
        val id: String = "",
        val name: String = "",
        @SerializedName("price_brl") val priceBrl: Int = 0,
        val minutes: Int = 0,
        val region: String? = null,
        val country: String? = null,
        val currency: String? = null,
        @SerializedName(value = "amount_minor", alternate = ["amountMinor"])
        val amountMinor: Long? = null,
        val amount: Double? = null,
        @SerializedName(value = "stripe_price_id", alternate = ["price_id", "priceId"])
        val priceId: String? = null,
        val languages: List<String>? = null,
        val interval: String? = null
    ) {
        /** Display price in the plan currency, e.g. "R$97", "€29", "CLP 24,900". */
        fun formattedPrice(): String {
            val code = (currency ?: "brl").uppercase(java.util.Locale.US)
            val cur = try {
                java.util.Currency.getInstance(code)
            } catch (_: Exception) {
                null
            }
            val fractionDigits = cur?.defaultFractionDigits?.takeIf { it >= 0 } ?: 2
            val major: Double = when {
                amountMinor != null ->
                    amountMinor.toDouble() / Math.pow(10.0, fractionDigits.toDouble())
                amount != null -> amount
                else -> priceBrl.toDouble()
            }
            val format = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.getDefault())
            if (cur != null) format.currency = cur
            val whole = major == Math.floor(major)
            format.minimumFractionDigits = if (whole) 0 else fractionDigits
            format.maximumFractionDigits = if (whole) 0 else fractionDigits
            return format.format(major)
        }
    }

    fun deviceCountry(): String =
        java.util.Locale.getDefault().country.uppercase(java.util.Locale.US).ifBlank { "BR" }

    // ---- Receptionist languages (pt, es, en, fr, pl, de, it, nl) ----

    data class LanguageOption(val code: String, val label: String, val voiceLanguage: String)

    val supportedLanguages = listOf(
        LanguageOption("pt", "Português", "pt-BR"),
        LanguageOption("es", "Español", "es-ES"),
        LanguageOption("en", "English", "en-US"),
        LanguageOption("fr", "Français", "fr-FR"),
        LanguageOption("pl", "Polski", "pl-PL"),
        LanguageOption("de", "Deutsch", "de-DE"),
        LanguageOption("it", "Italiano", "it-IT"),
        LanguageOption("nl", "Nederlands", "nl-NL")
    )

    fun voiceLanguageFor(code: String): String =
        supportedLanguages.firstOrNull { it.code == code.lowercase(java.util.Locale.US) }
            ?.voiceLanguage ?: "en-US"

    /** Pricing region for a device country, mirroring the backend catalogue regions. */
    fun regionForCountry(country: String): String = when (country.uppercase(java.util.Locale.US)) {
        "BR", "CA", "CL", "CO", "MX", "PE", "PL", "GB", "US", "UY" ->
            country.uppercase(java.util.Locale.US)
        // Spanish-speaking LatAm & Caribbean billed in USD.
        "AR", "BO", "CR", "CU", "DO", "EC", "GT", "HN", "NI", "PA", "PR", "PY", "SV", "VE" ->
            "LATAM_USD"
        "AT", "BE", "CH", "CY", "DE", "DK", "ES", "FI", "FR", "GR", "IE", "IS", "IT",
        "LI", "LU", "MT", "NL", "NO", "PT", "SE" -> "EU_WEST"
        "AL", "BA", "BG", "BY", "CZ", "EE", "HR", "HU", "LT", "LV", "MD", "ME", "MK",
        "RO", "RS", "SI", "SK", "UA" -> "EU_EAST"
        else -> "WORLD_MID"
    }

    /**
     * Default Receptionist languages by country/region (first = primary).
     * The device language is moved to the front when it is in the region's set,
     * so e.g. a French phone in Canada defaults to fr,en and a German phone in
     * EU_WEST to de first.
     */
    fun defaultLanguagesForCountry(country: String): List<String> {
        val base = when (regionForCountry(country)) {
            "BR" -> listOf("pt")
            "CA" -> listOf("en", "fr")
            "CL", "CO", "MX", "PE", "UY", "LATAM_USD" -> listOf("es")
            "PL" -> listOf("pl")
            "GB" -> listOf("en")
            "US" -> listOf("en", "es")
            "EU_WEST" -> listOf("en", "de", "fr", "es", "it", "nl", "pt")
            "EU_EAST" -> listOf("en", "pl", "de")
            else -> listOf("en") // WORLD_MID / WORLD
        }
        val deviceLang = java.util.Locale.getDefault().language.lowercase(java.util.Locale.US)
        return if (deviceLang in base) {
            listOf(deviceLang) + base.filter { it != deviceLang }
        } else {
            base
        }
    }

    /** Keep only supported codes, de-duplicated, order preserved (first = primary). */
    fun sanitizeLanguages(codes: List<String>): List<String> {
        val supported = supportedLanguages.map { it.code }.toSet()
        return codes.map { it.trim().lowercase(java.util.Locale.US).substringBefore("-") }
            .filter { it in supported }
            .distinct()
    }

    data class Usage(
        val allowed: Boolean = true,
        val reason: String? = null,
        val plan: String? = "free",
        @SerializedName("minutes_used") val minutesUsed: Int = 0,
        @SerializedName("minutes_left") val minutesLeft: Int = 15,
        val upgraded: Boolean = false,
        @SerializedName("payment_failed") val paymentFailed: Boolean = false,
        @SerializedName("subscription_status") val subscriptionStatus: String? = null,
        @SerializedName("paid_until_utc") val paidUntilUtc: String? = null,
        @SerializedName("cancel_at_period_end") val cancelAtPeriodEnd: Boolean = false
    ) {
        /**
         * True once a paid plan is (or was, within its paid period) active:
         * Stripe active/trialing, a PIX month still running, or the backend
         * gate allowing Auto. Not just [allowed], which also turns false
         * when minutes run out mid-subscription.
         */
        val hasPaidPlan: Boolean
            get() {
                val p = plan?.lowercase()
                if (p.isNullOrEmpty() || p == "free") return false
                if (allowed) return true
                val status = subscriptionStatus?.lowercase()
                if (status == "active" || status == "trialing") return true
                val until = paidUntilUtc ?: return false
                return try {
                    val normalized = if (until.endsWith("Z")) until else until + "Z"
                    java.time.Instant.parse(normalized).isAfter(java.time.Instant.now())
                } catch (_: Exception) {
                    false
                }
            }
    }

    data class LiveTokenResponse(
        val token: String = "",
        val model: String = "models/gemini-4-live",
        @SerializedName("voice_name") val voiceName: String = "Aoede",
        @SerializedName("voice_language") val voiceLanguage: String = "pt-BR",
        @SerializedName("websocket_url") val webSocketUrl: String = "",
        @SerializedName("system_instruction") val systemInstruction: String = "",
        @SerializedName("expires_at") val expiresAt: String = ""
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isLinked(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(KEY_TENANT_ID, null).isNullOrBlank() &&
            !p.getString(KEY_API_KEY, null).isNullOrBlank()
    }

    /**
     * True permanently once a paid subscription has been active. From then
     * on demo/test data never shows again — also after cancellation/expiry,
     * when only real calls, bookings and contacts remain visible.
     */
    fun isDemoPurged(context: Context): Boolean = prefs(context).getBoolean(KEY_DEMO_PURGED, false)

    fun purgeDemoData(context: Context) {
        prefs(context).edit().putBoolean(KEY_DEMO_PURGED, true).apply()
    }

    /**
     * Drop the tenant link only. Used solely after the backend answered
     * HTTP 401 (tenant unknown server-side) — never for offline/5xx errors,
     * which must keep the link so a paying user keeps their subscription.
     * Cached paid status/demo-purge belong to the dead tenant, so they go too.
     */
    fun clearTenantLink(context: Context) {
        prefs(context).edit()
            .remove(KEY_TENANT_ID).remove(KEY_API_KEY)
            .remove(KEY_FORWARDING_NUMBER).remove(KEY_CACHED_USAGE)
            .remove(KEY_DEMO_PURGED)
            .apply()
    }

    /**
     * Logout: wipe every Receptionist preference (tenant, key, forwarding,
     * greeting/settings, cached paid status, demo flag) so the next account
     * on this device never inherits the previous account's tenant/billing.
     */
    fun clearOnLogout(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** Last usage the backend returned; lets a paying user stay paid offline. */
    fun getCachedUsage(context: Context): Usage? {
        val json = prefs(context).getString(KEY_CACHED_USAGE, null) ?: return null
        return try {
            gson.fromJson(json, Usage::class.java)
        } catch (_: Exception) {
            null
        }
    }

    /** True when the last known backend usage says a paid plan is active. */
    fun hasCachedPaidPlan(context: Context): Boolean =
        getCachedUsage(context)?.hasPaidPlan == true

    private fun cacheUsage(context: Context, usage: Usage) {
        prefs(context).edit().putString(KEY_CACHED_USAGE, gson.toJson(usage)).apply()
        if (usage.hasPaidPlan) purgeDemoData(context)
    }

    fun getTenantId(context: Context): String? = prefs(context).getString(KEY_TENANT_ID, null)
    fun getApiKey(context: Context): String? = prefs(context).getString(KEY_API_KEY, null)
    fun getBaseUrl(context: Context): String =
        prefs(context).getString(KEY_BASE_URL, PRODUCTION_BASE_URL) ?: PRODUCTION_BASE_URL

    fun getVoiceName(context: Context): String =
        prefs(context).getString(KEY_VOICE_NAME, "Aoede") ?: "Aoede"

    fun setVoiceName(context: Context, voice: String) {
        prefs(context).edit().putString(KEY_VOICE_NAME, voice).apply()
    }

    fun getMode(context: Context): String =
        prefs(context).getString(KEY_MODE, "manual") ?: "manual"

    fun setMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_MODE, mode).apply()
    }

    /** Owner-written greeting. Empty = standard greeting, no company/service named. */
    fun getGreeting(context: Context): String {
        val stored = (prefs(context).getString(KEY_GREETING, "") ?: "").trim()
        return if (stored in legacyDefaultGreetings) "" else stored
    }

    fun setGreeting(context: Context, greeting: String) {
        val value = greeting.trim()
        prefs(context).edit()
            .putString(KEY_GREETING, if (value in legacyDefaultGreetings) "" else value)
            .apply()
    }

    private val legacyDefaultGreetings = setOf(
        "Hello, thank you for calling ServiceApp. How can I help you today?",
        "Hello, you've reached ServiceApp. How can I help you and what appointment time works best?",
        "Dzień dobry, dodzwoniłeś się do ServiceApp. W czym mogę pomóc i jaki termin wizyty zapisać?"
    )

    /** Standard greeting in the selected language; names no company or service. */
    fun standardGreeting(context: Context): String = when (primaryLanguage(context)) {
        "pt" -> "Olá, obrigado por ligar. Como posso ajudar?"
        "es" -> "Hola, gracias por llamar. ¿En qué puedo ayudarle?"
        "fr" -> "Bonjour, merci de votre appel. Comment puis-je vous aider ?"
        "pl" -> "Dzień dobry, dziękuję za telefon. W czym mogę pomóc?"
        "de" -> "Guten Tag, vielen Dank für Ihren Anruf. Wie kann ich Ihnen helfen?"
        "it" -> "Buongiorno, grazie per aver chiamato. Come posso aiutarla?"
        "nl" -> "Goedendag, bedankt voor uw telefoontje. Waarmee kan ik u helpen?"
        else -> "Hello, thank you for calling. How can I help you?"
    }

    fun getWorkHours(context: Context): String =
        prefs(context).getString(KEY_HOURS, "Mon-Fri 09:00-18:00") ?: "Mon-Fri 09:00-18:00"

    fun setWorkHours(context: Context, hours: String) {
        prefs(context).edit().putString(KEY_HOURS, hours).apply()
    }

    fun getTransferPhone(context: Context): String =
        prefs(context).getString(KEY_TRANSFER_PHONE, "") ?: ""

    fun setTransferPhone(context: Context, phone: String) {
        prefs(context).edit().putString(KEY_TRANSFER_PHONE, phone).apply()
    }

    fun getForwardingNumber(context: Context): String? =
        prefs(context).getString(KEY_FORWARDING_NUMBER, null)

    fun getRingDelay(context: Context): Int = prefs(context).getInt(KEY_RING_DELAY, 15)
    fun setRingDelay(context: Context, sec: Int) { prefs(context).edit().putInt(KEY_RING_DELAY, sec).apply() }

    fun getVisitDuration(context: Context): Int = prefs(context).getInt(KEY_VISIT_DURATION, 60)
    fun setVisitDuration(context: Context, min: Int) { prefs(context).edit().putInt(KEY_VISIT_DURATION, min).apply() }

    /** Accepted Receptionist languages, comma-separated, primary first. */
    fun getAcceptedLanguages(context: Context): String {
        val stored = prefs(context).getString(KEY_LANGUAGES, null)
        val codes = if (stored.isNullOrBlank()) {
            defaultLanguagesForCountry(deviceCountry())
        } else {
            sanitizeLanguages(stored.split(","))
                .ifEmpty { defaultLanguagesForCountry(deviceCountry()) }
        }
        return codes.joinToString(",")
    }

    fun getAcceptedLanguageCodes(context: Context): List<String> =
        getAcceptedLanguages(context).split(",").filter { it.isNotBlank() }

    /** Primary (first) Receptionist language; drives voice + demo recordings. */
    fun primaryLanguage(context: Context): String =
        getAcceptedLanguageCodes(context).firstOrNull() ?: "en"

    fun setAcceptedLanguages(context: Context, langs: String, markExplicit: Boolean = true) {
        val codes = sanitizeLanguages(langs.split(","))
            .ifEmpty { defaultLanguagesForCountry(deviceCountry()) }
        val editor = prefs(context).edit().putString(KEY_LANGUAGES, codes.joinToString(","))
        if (markExplicit) editor.putBoolean(KEY_LANGUAGES_EXPLICIT, true)
        editor.apply()
    }

    fun hasExplicitLanguages(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LANGUAGES_EXPLICIT, false)

    /**
     * Adopt the languages the backend returns for the device country/region,
     * unless the user already picked languages explicitly. Device language
     * stays primary when it is in the backend's set.
     */
    fun adoptPlanLanguages(context: Context, languages: List<String>?) {
        if (hasExplicitLanguages(context) || languages.isNullOrEmpty()) return
        val codes = sanitizeLanguages(languages)
        if (codes.isEmpty()) return
        val deviceLang = java.util.Locale.getDefault().language.lowercase(java.util.Locale.US)
        val ordered = if (deviceLang in codes) {
            listOf(deviceLang) + codes.filter { it != deviceLang }
        } else {
            codes
        }
        setAcceptedLanguages(context, ordered.joinToString(","), markExplicit = false)
    }

    fun isSmsEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SMS_CONFIRM, true)
    fun setSmsEnabled(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(KEY_SMS_CONFIRM, enabled).apply() }

    fun isWhatsappEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_WHATSAPP, true)
    fun setWhatsappEnabled(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(KEY_WHATSAPP, enabled).apply() }

    fun isPushEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_PUSH, true)
    fun setPushEnabled(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(KEY_PUSH, enabled).apply() }

    fun link(context: Context, tenantId: String, apiKey: String, baseUrl: String = PRODUCTION_BASE_URL) {
        prefs(context).edit()
            .putString(KEY_TENANT_ID, tenantId)
            .putString(KEY_API_KEY, apiKey)
            .putString(KEY_BASE_URL, baseUrl.trimEnd('/'))
            .apply()
    }

    fun buildConfigFromPrefs(context: Context): ReceptionistConfig {
        val mode = getMode(context)
        val langs = getAcceptedLanguages(context)
        val primaryLang = voiceLanguageFor(primaryLanguage(context))
        return ReceptionistConfig(
            businessName = "ServiceApp",
            receptionistName = "Sofia",
            greetingStyle = "company",
            greetingText = getGreeting(context).ifBlank { null },
            hoursText = getWorkHours(context),
            transferNumber = getTransferPhone(context).ifBlank { null },
            bookingEnabled = mode == "calendar",
            voiceName = getVoiceName(context),
            voiceLanguage = primaryLang,
            speakingStyle = "warm_natural",
            mode = mode,
            ringDelaySeconds = getRingDelay(context),
            visitDurationMinutes = getVisitDuration(context),
            acceptedLanguages = langs,
            smsConfirmation = isSmsEnabled(context),
            whatsappSummaries = isWhatsappEnabled(context),
            pushNotifications = isPushEnabled(context)
        )
    }

    fun applyRemoteConfig(context: Context, cfg: ReceptionistConfig) {
        cfg.voiceName?.takeIf { it.isNotBlank() }?.let { setVoiceName(context, it) }
        cfg.mode?.takeIf { it.isNotBlank() }?.let { setMode(context, it) }
        setGreeting(context, cfg.greetingText ?: "")
        cfg.hoursText?.takeIf { it.isNotBlank() }?.let { setWorkHours(context, it) }
        cfg.transferNumber?.let { setTransferPhone(context, it) }
        cfg.ringDelaySeconds?.takeIf { it > 0 }?.let { setRingDelay(context, it) }
        cfg.visitDurationMinutes?.takeIf { it > 0 }?.let { setVisitDuration(context, it) }
        // Only sync languages back once the user picked them explicitly;
        // otherwise the country/region default above stays in charge.
        if (hasExplicitLanguages(context)) {
            cfg.acceptedLanguages?.takeIf { it.isNotBlank() }
                ?.let { setAcceptedLanguages(context, it, markExplicit = false) }
        }
        cfg.smsConfirmation?.let { setSmsEnabled(context, it) }
        cfg.whatsappSummaries?.let { setWhatsappEnabled(context, it) }
        cfg.pushNotifications?.let { setPushEnabled(context, it) }
    }

    suspend fun provisionTenantIfNeeded(
        context: Context,
        userId: String? = null,
        businessName: String? = null,
        ownerName: String? = null,
        phone: String? = null
    ): TenantInfo = withContext(Dispatchers.IO) {
        if (isLinked(context)) {
            try {
                return@withContext getTenantInfo(context)
            } catch (e: HttpException) {
                // Only HTTP 401 means the tenant no longer exists server-side.
                // Offline/timeout/5xx must keep the link (and subscription)
                // and surface the error instead of provisioning a new tenant.
                if (e.code != 401) throw e
                clearTenantLink(context)
            }
        }
        // With a login token, omit user_id so the backend derives the
        // tenant owner from the authenticated Bearer identity and can
        // recover that owner's existing tenant (an "android-<id>" user_id
        // can never match the identity, so recovery answered 401 and the
        // tab showed "No connection"). Without a login, keep the legacy
        // device id so guest provisioning is unchanged.
        val token = loginToken(context)
        val bodyMap = mutableMapOf<String, Any>(
            "business_name" to (businessName ?: "ServiceApp"),
            "owner_name" to (ownerName ?: ""),
            "phone" to (phone ?: ""),
            "language" to primaryLanguage(context),
            "country" to deviceCountry()
        )
        when {
            !userId.isNullOrBlank() -> bodyMap["user_id"] = userId
            token == null -> bodyMap["user_id"] =
                "android-${android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)}"
        }
        val reqBuilder = Request.Builder()
            .url("${getBaseUrl(context)}/api/tenants/provision")
            .header("Api-Key", APP_API_KEY)
        if (token != null) reqBuilder.header("Authorization", "Bearer $token")
        val req = reqBuilder.post(jsonBody(gson.toJson(bodyMap))).build()

        executeWithTimeoutRetryOnce(req).use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val bodyStr = resp.body?.string() ?: throw IOException("Empty response")
            val info = gson.fromJson(bodyStr, TenantInfo::class.java)
            if (!info.apiKey.isNullOrBlank()) {
                link(context, info.id, info.apiKey, getBaseUrl(context))
            }
            info.phones.firstOrNull { it.status == "active" }?.phoneNumber?.let {
                prefs(context).edit().putString(KEY_FORWARDING_NUMBER, it).apply()
            }
            info.config?.let { applyRemoteConfig(context, it) }
            info
        }
    }

    private fun authedRequestBuilder(context: Context, path: String): Request.Builder {
        val apiKey = getApiKey(context) ?: throw IOException("Tenant not linked")
        return Request.Builder()
            .url("${getBaseUrl(context)}/$path")
            .header("Api-Key", APP_API_KEY)
            .header("x-api-key", apiKey)
    }

    suspend fun getTenantInfo(context: Context): TenantInfo = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val info = gson.fromJson(resp.body?.string(), TenantInfo::class.java)
            info.phones.firstOrNull { it.status == "active" }?.phoneNumber?.let {
                prefs(context).edit().putString(KEY_FORWARDING_NUMBER, it).apply()
            }
            info.config?.let { applyRemoteConfig(context, it) }
            info
        }
    }

    suspend fun saveConfig(context: Context, config: ReceptionistConfig) = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/config")
                .put(jsonBody(gson.toJson(config))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
        }
    }

    suspend fun listCalls(context: Context): List<CallRecord> = withContext(Dispatchers.IO) {
        if (getTenantId(context) == null) return@withContext emptyList()
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/calls").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val type = object : TypeToken<List<CallRecord>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    suspend fun updateCallStatus(context: Context, callId: String, status: String) = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/calls/$callId")
                .patch(jsonBody(gson.toJson(mapOf("status" to status)))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
        }
    }

    suspend fun listBookings(context: Context): List<BookingRecord> = withContext(Dispatchers.IO) {
        if (getTenantId(context) == null) return@withContext emptyList()
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/bookings").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val type = object : TypeToken<List<BookingRecord>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    suspend fun getUsage(context: Context): Usage = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/usage").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val usage = gson.fromJson(resp.body?.string(), Usage::class.java)
            if (usage != null) cacheUsage(context, usage)
            usage
        }
    }

    suspend fun listPlans(context: Context): List<Plan> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${getBaseUrl(context)}/api/billing/plans?country=${deviceCountry()}")
            .header("Api-Key", APP_API_KEY)
            .get()
            .build()
        executeWithTimeoutRetryOnce(req).use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val type = object : TypeToken<List<Plan>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    /**
     * Stripe hosted Checkout URL for a Receptionist plan. The backend creates the
     * Checkout Session with mode=subscription using the plan's existing Stripe
     * Price for the device country/region; activation arrives via webhook/verify.
     */
    /** Null = existing subscription updated in place (plan change), no Checkout needed. */
    suspend fun checkoutUrl(context: Context, plan: Plan, allowStaleRecovery: Boolean = true): String? = withContext(Dispatchers.IO) {
        val body = mutableMapOf<String, Any>(
            "plan" to plan.id,
            "country" to deviceCountry(),
            "region" to (plan.region ?: regionForCountry(deviceCountry())),
            "language" to primaryLanguage(context),
            "languages" to getAcceptedLanguageCodes(context)
        )
        plan.priceId?.takeIf { it.isNotBlank() }?.let {
            body["price_id"] = it
            body["priceId"] = it
        }
        // 401 stale-tenant recovery + timeout retry: authedExecute.
        // Surface the backend's own billing error (httpError) so a
        // Stripe/config failure is diagnosable, not "could not connect".
        authedExecute(context, allowStaleRecovery) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/checkout")
                .post(jsonBody(gson.toJson(body))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val obj = gson.fromJson(resp.body?.string(), Map::class.java)
            if (obj["updated"] as? Boolean == true) {
                null
            } else {
                obj["url"] as? String ?: throw IOException("Missing checkout url")
            }
        }
    }

    /** Cancel at period end via the backend (access continues until paid-until). */
    suspend fun cancelSubscription(context: Context): Boolean = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/cancel")
                .post(jsonBody("{}")).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val obj = gson.fromJson(resp.body?.string(), Map::class.java)
            obj["cancelled"] as? Boolean ?: false
        }
    }

    suspend fun getForwarding(context: Context): ForwardingPayload = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/forwarding").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val payload = gson.fromJson(resp.body?.string(), ForwardingPayload::class.java)
            prefs(context).edit().putString(KEY_FORWARDING_NUMBER, payload.forwardingNumber).apply()
            payload
        }
    }

    suspend fun requestLiveToken(context: Context): LiveTokenResponse = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/live-token")
                .post(jsonBody("{}")).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            gson.fromJson(resp.body?.string(), LiveTokenResponse::class.java)
        }
    }

    suspend fun fetchVoicePreviewWav(context: Context, voiceName: String, language: String, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val body = gson.toJson(mapOf("voice_name" to voiceName, "language" to language, "text" to text))
            authedExecute(context) { tid ->
                authedRequestBuilder(context, "api/tenants/$tid/voice-preview")
                    .post(jsonBody(body)).build()
            }.use { resp ->
                if (!resp.isSuccessful) throw httpError(resp)
                resp.body?.bytes() ?: throw IOException("Empty WAV response")
            }
        }

    suspend fun registerFcmToken(context: Context, fcmToken: String) = withContext(Dispatchers.IO) {
        if (getTenantId(context) == null) return@withContext
        val body = gson.toJson(mapOf("token" to fcmToken, "platform" to "android"))
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/push-token")
                .post(jsonBody(body)).build()
        }.close()
    }
}

package pl.mobilemanagement.izarzadca.receptionist

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import timber.log.Timber

/**
 * Unified Android client for the ServiceApp AI Receptionist backend hosted inside the
 * existing Elastic Beanstalk WebService (1:1 parity with iOS ReceptionistAPI.swift).
 */
object ReceptionistApi {

    private const val PREFS_NAME = "serviceapp_receptionist_portable_prefs"
    private const val LEGACY_PREFS_NAME = "serviceapp_receptionist_prefs"
    private const val LEGACY_CALENDAR_EVENT_URIS_KEY = "device_calendar_event_uris_json"
    private const val FCM_PREFS_NAME = "serviceapp_receptionist_fcm_lifecycle_prefs"
    private const val KEY_FCM_MIGRATED_EPOCH_PREFIX = "fcm_cleanup_migrated_epoch_"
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
    private const val KEY_CACHED_CONFIG = "cached_config_json"
    private const val KEY_GOOGLE_CALENDAR_CONNECTED = "google_calendar_connected"
    private const val KEY_FCM_EPOCH_PREFIX = "fcm_registration_epoch_"
    private const val KEY_FCM_LOGOUT_PENDING_PREFIX = "fcm_logout_pending_"
    private const val KEY_FCM_LOGOUT_BEARER_PREFIX = "fcm_logout_bearer_"
    private const val KEY_FCM_REGISTERED_TOKEN_PREFIX = "fcm_registered_token_"
    // Cleanup records are isolated from the active tenant link and survive account changes.
    private const val KEY_FCM_CLEANUP_PENDING_PREFIX = "fcm_cleanup_pending_"
    private const val KEY_FCM_CLEANUP_API_KEY_PREFIX = "fcm_cleanup_api_key_"
    private const val KEY_FCM_CLEANUP_BEARER_PREFIX = "fcm_cleanup_bearer_"
    private const val KEY_FCM_CLEANUP_TOKEN_PREFIX = "fcm_cleanup_token_"
    private const val KEY_FCM_CLEANUP_EPOCH_PREFIX = "fcm_cleanup_epoch_"
    private const val FCM_UNREGISTER_WORK_PREFIX = "serviceapp_fcm_unregister_"
    private const val FCM_UNREGISTER_TENANT_INPUT = "tenant_id"
    private const val KEY_SESSION_GENERATION = "auth_session_generation"
    private const val KEY_ACTIVE_LINK_INVALIDATED = "active_tenant_link_invalidated"

    const val PRODUCTION_BASE_URL = "https://api-mobile-eu.propertiesplatform.com"
    private const val APP_API_KEY = "058b1cda-9f08-400b-9da7-dda747e91cd0"

    internal fun isTerminalFcmCleanupStatus(statusCode: Int): Boolean =
        statusCode in 400..499 && statusCode !in setOf(408, 425, 429)

    internal fun isMatchingFcmCleanupEpoch(
        pending: Boolean,
        storedEpoch: Long,
        expectedEpoch: Long
    ): Boolean = pending && storedEpoch == expectedEpoch

    private val gson = Gson()
    private val tenantPushTokenMutex = Mutex()
    private val pushTokenEpochLock = Any()
    private val sessionLifecycleLock = Any()
    private val jsonMediaType: MediaType = "application/json; charset=utf-8".toMediaType()
    private fun jsonBody(json: String): RequestBody = json.toRequestBody(jsonMediaType)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * HTTP failure with status code and the backend's stable error code
     * (e.g. "tenant_recovery_requires_login"); network/offline failures
     * stay plain IOException. The message is user-facing: raw JSON error
     * bodies are never shown.
     */
    class HttpException(
        val code: Int,
        message: String = "HTTP $code",
        val errorCode: String? = null,
        val action: String? = null
    ) : IOException(message)

    /**
     * Login access token (Account/Token), stored by TokenDataSource in the
     * "izarzadca_preference" prefs under "token". Sent as Authorization:
     * Bearer on provision/recovery and tenant calls: the backend returns an existing
     * tenant only to its owner, proven by the authenticated identity (or
     * the tenant x-api-key), never by a guessed user_id alone.
     */
    private fun loginToken(context: Context): String? {
        val raw = context.applicationContext
            .getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE)
            .getString("token", null)
        return normalizeLoginToken(raw)
    }

    /** True only when a non-empty normalized account access token exists. */
    fun hasAuthenticatedLogin(context: Context): Boolean = loginToken(context) != null

    /**
     * Raw login token with every leading "Bearer " prefix removed
     * (iOS Helper.rawToken parity). TokenDataSource stores the raw
     * access_token, but a token that already carried the prefix must
     * never produce a doubled "Bearer Bearer <token>" header.
     */
    internal fun normalizeLoginToken(raw: String?): String? {
        var token = raw?.trim()?.trim('"')?.trim() ?: return null
        while (token.startsWith("Bearer", ignoreCase = true)) {
            // Reject a bare "Bearer" or "Bearer " instead of accidentally
            // treating the scheme itself as the access token.
            if (token.length == 6) return null
            if (!token.regionMatches(0, "Bearer ", 0, 7, ignoreCase = true)) break
            token = token.substring(7).trim().trim('"').trim()
            if (token.isBlank()) return null
        }
        return token.takeIf { it.isNotBlank() }
    }

    /**
     * Signed-in account identity for provision `user_id` — NEVER the
     * device id (iOS loginIdentity() parity, build 187 root cause:
     * tenants owned by "android-<ANDROID_ID>" can never match the
     * login Bearer, so recovery dead-ended in HTTP 401
     * tenant_recovery_requires_login). Read from the archived profile
     * UserProfileDataSource stores as JSON under "profile" in the
     * same prefs as the token: userId first, then e-mail. The backend
     * derives ownership from the verified Bearer (OWIN opaque token:
     * UserName + Id GUID); this is only the lookup hint. Null means
     * omit `user_id` and let the Bearer identify the account.
     */
    private fun loginIdentity(context: Context): String? {
        val json = context.applicationContext
            .getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE)
            .getString("profile", null) ?: return null
        return try {
            val profile = gson.fromJson(json, Map::class.java)
            listOf("userId", "email")
                .firstNotNullOfOrNull { key ->
                    (profile[key] as? String)?.trim()?.takeIf { it.isNotBlank() }
                }
        } catch (_: Exception) {
            null
        }
    }

    /** Localized, user-facing text for an expired/unproven login session. */
    private fun signInAgainMessage(): String = ReceptionistStrings.tr(
        "Your session has expired. Please sign in again to reconnect your AI Receptionist.",
        "Twoja sesja wygasła. Zaloguj się ponownie, aby połączyć AI Recepcjonistkę.",
        "A sua sessão expirou. Inicie sessão novamente para reconectar a Recepcionista IA.",
        "Tu sesión ha caducado. Inicia sesión de nuevo para reconectar tu Recepcionista IA."
    )

    /** Localized text for a backend "retry" action (e.g. 503 self-heal check). */
    private fun retryLaterMessage(): String = ReceptionistStrings.tr(
        "Your Receptionist is temporarily unavailable. Please retry in a moment — your account and subscription are safe.",
        "Recepcjonistka jest chwilowo niedostępna. Spróbuj ponownie za chwilę — Twoje konto i subskrypcja są bezpieczne.",
        "A Recepcionista está temporariamente indisponível. Tente novamente daqui a pouco — a sua conta e subscrição estão seguras.",
        "Tu Recepcionista no está disponible temporalmente. Inténtalo de nuevo en un momento: tu cuenta y suscripción están seguras."
    )

    /**
     * User-facing text for an HTTP failure (iOS friendlyAuthMessage
     * parity): auth failures and backend action "sign_in" show the
     * localized sign-in-again text, action "retry" the localized
     * retry text, a human server message is shown as-is, and a raw
     * snake_case error code / JSON body is NEVER shown.
     */
    internal fun friendlyHttpMessage(
        code: Int,
        errorCode: String?,
        action: String?,
        serverMessage: String?
    ): String = when {
        code == 401 || action == "sign_in" ||
            errorCode in setOf(
                "tenant_recovery_requires_login", "tenant_unauthorized",
                "unauthorized", "invalid_token", "token_expired"
            ) -> signInAgainMessage()
        action == "retry" || errorCode == "receptionist_unavailable" ->
            retryLaterMessage()
        !serverMessage.isNullOrBlank() &&
            !(serverMessage.contains("_") && !serverMessage.contains(" ")) ->
            "HTTP $code: $serverMessage"
        else -> "HTTP $code"
    }

    /** One retry on timeout (connect/read/write); other failures propagate. */
    private fun executeWithTimeoutRetryOnce(req: Request): Response =
        try {
            httpClient.newCall(req).execute()
        } catch (_: SocketTimeoutException) {
            httpClient.newCall(req).execute()
        }

    /**
     * Real server error, not a generic offline error. The backend answers
     * JSON {"error": "<code>", "message": "<text>"} (backend164): keep the
     * stable code for recovery logic, show the server message for other
     * failures, and map auth failures to a friendly sign-in-again text
     * instead of raw "HTTP 401: {...tenant_recovery_requires_login...}".
     */
    private fun httpError(resp: Response): HttpException {
        val body = try {
            resp.body?.string()?.trim()?.take(500)
        } catch (_: Exception) {
            null
        }
        var errorCode: String? = null
        var serverMessage: String? = null
        var action: String? = null
        if (!body.isNullOrBlank() && body.startsWith("{")) {
            try {
                val obj = gson.fromJson(body, Map::class.java)
                errorCode = obj["error"] as? String
                serverMessage = obj["message"] as? String
                action = obj["action"] as? String
            } catch (_: Exception) {
                // Non-JSON body: friendlyHttpMessage shows only the status.
            }
        }
        return HttpException(
            resp.code,
            friendlyHttpMessage(resp.code, errorCode, action, serverMessage),
            errorCode,
            action
        )
    }

    /**
     * Tenant-authed request (parity with iOS ReceptionistAPI.request):
     * timeout retried once; on HTTP 401 only, re-provision/recover and
     * retry the original request once against the recovered tenant.
     * The stored link is NOT cleared first: the stored tenant x-api-key
     * is ownership proof for a tenant created under the legacy device
     * owner id, and clearing it before recovery (the old behaviour)
     * destroyed the only proof that could preserve that tenant and its
     * subscription. Provision overwrites the link on success; on failure
     * the link and cached paid status stay for the next retry.
     * Offline/5xx keep the link (and subscription) and surface as-is.
     */
    private suspend fun authedExecute(
        context: Context,
        allowStaleRecovery: Boolean = true,
        expectedSessionGeneration: Long = currentSessionGeneration(context),
        build: (tenantId: String) -> Request
    ): Response {
        val tid = synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session changed before the Receptionist request started.")
            }
            getTenantId(context) ?: throw IOException("Tenant not linked")
        }
        val resp = executeWithTimeoutRetryOnce(build(tid))
        if (resp.code != 401 || !allowStaleRecovery) return resp
        resp.close()
        synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration ||
                getTenantId(context) != tid) {
                throw IllegalStateException("Login session or Receptionist tenant changed; recovery was cancelled.")
            }
        }
        provisionInternal(
            context, userId = null, businessName = null, ownerName = null, phone = null,
            expectedSessionGeneration = expectedSessionGeneration,
            isSessionRecovery = true
        )
        val newTid = synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session ended during Receptionist recovery.")
            }
            getTenantId(context) ?: throw IOException("Tenant not linked")
        }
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

    data class VoiceOption(
        val id: String,
        val name: String,
        val gender: String,
        val style: String,
        val languages: List<String> = emptyList()
    )

    data class ForwardingVerification(val verified: Boolean = false)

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

    /** Brazilian CPF/CNPJ checksum validation, shared with the iOS PIX payer flow. */
    fun normalizeBrazilianTaxId(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        if (digits.length == 11) {
            if (digits.all { it == digits.first() }) return null
            var sum = 0
            for (i in 0 until 9) sum += (digits[i] - '0') * (10 - i)
            var d1 = 11 - (sum % 11); if (d1 >= 10) d1 = 0
            if (d1 != digits[9] - '0') return null
            sum = 0
            for (i in 0 until 10) sum += (digits[i] - '0') * (11 - i)
            var d2 = 11 - (sum % 11); if (d2 >= 10) d2 = 0
            return if (d2 == digits[10] - '0') digits else null
        }
        if (digits.length == 14) {
            if (digits.all { it == digits.first() }) return null
            val w1 = intArrayOf(5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2)
            var sum = 0
            for (i in 0 until 12) sum += (digits[i] - '0') * w1[i]
            val rem1 = sum % 11
            val d1 = if (rem1 < 2) 0 else 11 - rem1
            if (d1 != digits[12] - '0') return null
            val w2 = intArrayOf(6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2)
            sum = 0
            for (i in 0 until 13) sum += (digits[i] - '0') * w2[i]
            val rem2 = sum % 11
            val d2 = if (rem2 < 2) 0 else 11 - rem2
            return if (d2 == digits[13] - '0') digits else null
        }
        return null
    }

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

    private val portablePrefsMigrationLock = Any()

    /**
     * Migrate portable Receptionist settings out of the legacy mixed preference
     * file. Device-local FCM keys and calendar event URIs are migrated to their
     * own excluded files and are deliberately not copied into portable backup.
     */
    private fun prefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        val target = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(portablePrefsMigrationLock) {
            val legacy = app.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val portableValues = legacy.all.filter { (key, _) ->
                !key.startsWith("fcm_") &&
                    key != KEY_SESSION_GENERATION &&
                    key != KEY_TENANT_ID && key != KEY_API_KEY &&
                    key != LEGACY_CALENDAR_EVENT_URIS_KEY
            }
            if (portableValues.isNotEmpty()) {
                val editor = target.edit()
                portableValues.forEach { (key, value) ->
                    when (value) {
                        is String -> editor.putString(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toMutableSet())
                    }
                }
                check(editor.commit()) { "Unable to migrate portable Receptionist preferences" }
                val removeLegacy = legacy.edit()
                portableValues.keys.forEach { removeLegacy.remove(it) }
                check(removeLegacy.commit()) { "Unable to retire legacy portable Receptionist preferences" }
            }
        }
        return target
    }

    private val fcmPrefsMigrationLock = Any()

    /**
     * Keep device-bound FCM credentials and logout work out of the portable
     * Receptionist preferences so backup/restore can retain calendar history
     * and ordinary user settings without copying device tokens or credentials.
     * Migrate old keys durably before removing them from the legacy file.
     */
    private fun fcmPrefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        val target = app.getSharedPreferences(FCM_PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(fcmPrefsMigrationLock) {
            // Earlier builds briefly placed active tenant credentials in the
            // portable backup file. Move them into excluded lifecycle storage
            // before any reader can use the active link.
            val portable = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val portableTenantId = portable.getString(KEY_TENANT_ID, null)
            val portableApiKey = portable.getString(KEY_API_KEY, null)
            if (portableTenantId != null || portableApiKey != null) {
                val migrateCredentials = target.edit()
                if (portableTenantId != null && !target.contains(KEY_TENANT_ID)) {
                    migrateCredentials.putString(KEY_TENANT_ID, portableTenantId)
                }
                if (portableApiKey != null && !target.contains(KEY_API_KEY)) {
                    migrateCredentials.putString(KEY_API_KEY, portableApiKey)
                }
                check(migrateCredentials.commit()) { "Unable to secure Receptionist tenant credentials" }
                check(portable.edit().remove(KEY_TENANT_ID).remove(KEY_API_KEY).commit()) {
                    "Unable to remove Receptionist credentials from portable preferences"
                }
            }
            val legacy = app.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val oldValues = legacy.all.filter { (key, _) ->
                key.startsWith("fcm_") || key == KEY_SESSION_GENERATION ||
                    key == KEY_TENANT_ID || key == KEY_API_KEY
            }
            if (oldValues.isNotEmpty()) {
                val editor = target.edit()
                oldValues.forEach { (key, value) ->
                    when (value) {
                        is String -> editor.putString(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toMutableSet())
                    }
                }
                check(editor.commit()) { "Unable to migrate Receptionist FCM lifecycle preferences" }
                val removeLegacy = legacy.edit()
                oldValues.keys.forEach { removeLegacy.remove(it) }
                check(removeLegacy.commit()) { "Unable to retire legacy Receptionist FCM preferences" }
            }
        }
        return target
    }

    fun isLinked(context: Context): Boolean =
        !getTenantId(context).isNullOrBlank() && !getApiKey(context).isNullOrBlank()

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
     * Drop the tenant link only. Recovery no longer calls this before
     * re-provisioning (the stored x-api-key is ownership proof, see
     * authedExecute); it stays for explicit unlinking. Cached paid status
     * belongs to the dead tenant, so it goes too — but demo-purge is
     * permanent once a paid plan was active, so it is kept.
     */
    fun clearTenantLink(context: Context) {
        fcmPrefs(context).edit().remove(KEY_TENANT_ID).remove(KEY_API_KEY).apply()
        prefs(context).edit()
            .remove(KEY_FORWARDING_NUMBER).remove(KEY_CACHED_USAGE).remove(KEY_CACHED_CONFIG)
            .remove(KEY_GOOGLE_CALENDAR_CONNECTED)
            .apply()
    }

    /**
     * Logout: wipe every Receptionist preference (tenant, key, forwarding,
     * greeting/settings, cached paid status, demo flag) so the next account
     * on this device never inherits the previous account's tenant/billing.
     */
    fun clearOnLogout(context: Context) {
        synchronized(sessionLifecycleLock) {
            // Do not let a failed legacy lifecycle migration prevent the independent
            // credential stores from being cleared. Relinking is blocked because link()
            // must complete this migration and persist a new valid lifecycle state.
            val lifecyclePersisted = try {
                val lifecycle = fcmPrefs(context)
                val nextSessionGeneration = lifecycle.getLong(KEY_SESSION_GENERATION, 0L) + 1L
                lifecycle.edit()
                    .putLong(KEY_SESSION_GENERATION, nextSessionGeneration)
                    .putBoolean(KEY_ACTIVE_LINK_INVALIDATED, true)
                    .remove(KEY_TENANT_ID)
                    .remove(KEY_API_KEY)
                    .commit()
            } catch (_: Exception) {
                // fcmPrefs() may fail while migrating legacy keys. Still attempt
                // the raw excluded lifecycle file so active credentials are
                // invalidated independently of that migration.
                try {
                    val rawLifecycle = context.applicationContext
                        .getSharedPreferences(FCM_PREFS_NAME, Context.MODE_PRIVATE)
                    rawLifecycle.edit()
                        .putLong(KEY_SESSION_GENERATION,
                            rawLifecycle.getLong(KEY_SESSION_GENERATION, 0L) + 1L)
                        .putBoolean(KEY_ACTIVE_LINK_INVALIDATED, true)
                        .remove(KEY_TENANT_ID)
                        .remove(KEY_API_KEY)
                        .commit()
                } catch (_: Exception) {
                    false
                }
            }
            val accountSettingsCleared = try {
                prefs(context).edit().clear().commit()
            } catch (_: Exception) {
                false
            }
            check(lifecyclePersisted && accountSettingsCleared) {
                "Receptionist logout state was not fully persisted"
            }
        }
    }

    private fun currentSessionGeneration(context: Context): Long =
        fcmPrefs(context).getLong(KEY_SESSION_GENERATION, 0L)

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

    fun getTenantId(context: Context): String? {
        if (fcmPrefs(context).getBoolean(KEY_ACTIVE_LINK_INVALIDATED, false)) return null
        return fcmPrefs(context).getString(KEY_TENANT_ID, null)
    }
    fun getApiKey(context: Context): String? {
        if (fcmPrefs(context).getBoolean(KEY_ACTIVE_LINK_INVALIDATED, false)) return null
        return fcmPrefs(context).getString(KEY_API_KEY, null)
    }
    fun getBaseUrl(context: Context): String {
        // Receptionist billing and the main ServiceApp payment APIs share the
        // EU production backend. Migrate any persisted standalone/legacy host.
        val stored = prefs(context).getString(KEY_BASE_URL, null)
        if (stored != PRODUCTION_BASE_URL) {
            prefs(context).edit().putString(KEY_BASE_URL, PRODUCTION_BASE_URL).apply()
        }
        return PRODUCTION_BASE_URL
    }

    fun isGoogleCalendarConnected(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GOOGLE_CALENDAR_CONNECTED, false)

    fun setGoogleCalendarConnected(context: Context, connected: Boolean) {
        prefs(context).edit().putBoolean(KEY_GOOGLE_CALENDAR_CONNECTED, connected).apply()
    }

    fun isDeviceCalendarSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean("device_calendar_sync_enabled", false)

    fun setDeviceCalendarSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("device_calendar_sync_enabled", enabled).apply()
    }

    fun getWorkingScheduleJson(context: Context): String? =
        prefs(context).getString("working_schedule_json", null)

    fun setWorkingScheduleJson(context: Context, value: String) {
        prefs(context).edit().putString("working_schedule_json", value).apply()
    }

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

    fun link(
        context: Context,
        tenantId: String,
        apiKey: String,
        baseUrl: String = PRODUCTION_BASE_URL,
        isNewAuthenticatedSession: Boolean = true,
        expectedSessionGeneration: Long? = null
    ) {
        // Wait for any in-flight registration/cleanup HTTP operation before
        // activating this tenant. This prevents an old DELETE from racing a new
        // same-tenant login and removing the newly registered token.
        runBlocking(Dispatchers.IO) {
            tenantPushTokenMutex.withLock {
                // Complete any legacy logout migration before replacing the active tenant.
                migrateLegacyPendingFcmUnregistrations(context)
                synchronized(sessionLifecycleLock) {
                    if (expectedSessionGeneration != null &&
                        currentSessionGeneration(context) != expectedSessionGeneration) {
                        throw IllegalStateException("Login session ended before tenant link activation.")
                    }
                    val ordinary = prefs(context)
                    val lifecycle = fcmPrefs(context)
                    val previousTenantId = lifecycle.getString(KEY_TENANT_ID, null)
                    // A legacy logout migration invalidates the old link even if this
                    // provisioning call originally entered through the recovery path.
                    val startsNewSession = isNewAuthenticatedSession ||
                        lifecycle.getBoolean(KEY_ACTIVE_LINK_INVALIDATED, false)
                    if (startsNewSession) {
                        bumpPushTokenEpoch(context, tenantId)
                    }
                    val editor = ordinary.edit()
                    if (previousTenantId != tenantId || startsNewSession) {
                        // A re-login after logout is a new local tenant session even when
                        // the backend returns the same tenant ID; do not inherit stale cache.
                        editor.remove(KEY_CACHED_USAGE).remove(KEY_FORWARDING_NUMBER).remove(KEY_CACHED_CONFIG)
                    }
                    editor.putString(KEY_BASE_URL, PRODUCTION_BASE_URL)
                    check(editor.commit()) { "Unable to persist Receptionist settings" }
                    check(lifecycle.edit()
                        .putString(KEY_TENANT_ID, tenantId)
                        .putString(KEY_API_KEY, apiKey)
                        .commit()) { "Unable to persist device-local Receptionist tenant credentials" }

                    if (startsNewSession) {
                        check(lifecycle.edit()
                            .remove(KEY_FCM_LOGOUT_PENDING_PREFIX + tenantId)
                            .remove(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId)
                            .remove(KEY_FCM_MIGRATED_EPOCH_PREFIX + tenantId)
                            .putBoolean(KEY_ACTIVE_LINK_INVALIDATED, false)
                            .commit()) { "Unable to activate Receptionist tenant link" }
                    }
                }
            }
        }
    }

    fun buildConfigFromPrefs(context: Context): ReceptionistConfig {
        val mode = getMode(context)
        val base = prefs(context).getString(KEY_CACHED_CONFIG, null)?.let {
            try { gson.fromJson(it, ReceptionistConfig::class.java) } catch (_: Exception) { null }
        } ?: ReceptionistConfig()
        // Start from the last server config, just like iOS buildBackendConfig(base:).
        // This prevents a settings save from silently erasing business services,
        // prices, owner details, facts, or other fields that Android does not edit.
        return base.copy(
            greetingText = getGreeting(context).ifBlank { null },
            hoursText = getWorkHours(context),
            transferNumber = getTransferPhone(context).ifBlank { null },
            bookingEnabled = mode == "calendar",
            voiceName = getVoiceName(context),
            voiceLanguage = voiceLanguageFor(primaryLanguage(context)),
            speakingStyle = base.speakingStyle ?: "warm_natural",
            mode = mode,
            ringDelaySeconds = getRingDelay(context),
            visitDurationMinutes = getVisitDuration(context),
            acceptedLanguages = if (hasExplicitLanguages(context)) getAcceptedLanguages(context) else (base.acceptedLanguages ?: getAcceptedLanguages(context)),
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
        val expectedSessionGeneration = currentSessionGeneration(context)
        if (isLinked(context)) {
            try {
                val existing = getTenantInfoInternal(context, expectedSessionGeneration)
                synchronized(sessionLifecycleLock) {
                    if (currentSessionGeneration(context) != expectedSessionGeneration) {
                        throw IllegalStateException("Login session ended while loading Receptionist settings.")
                    }
                }
                registerCurrentFcmToken(context)
                return@withContext existing
            } catch (e: HttpException) {
                // Only HTTP 401 means the stored tenant credentials no
                // longer authorize. Offline/timeout/5xx must keep the
                // link (and subscription) and surface the error instead
                // of provisioning a new tenant. On 401 fall through to
                // recovery WITHOUT clearing the link first: the stored
                // x-api-key is ownership proof for the existing tenant.
                if (e.code != 401) throw e
            }
        }
        val provisioned = provisionInternal(
            context, userId, businessName, ownerName, phone,
            expectedSessionGeneration = expectedSessionGeneration,
            isSessionRecovery = isLinked(context)
        )
        synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session ended during tenant provisioning.")
            }
        }
        registerCurrentFcmToken(context)
        provisioned
    }

    /**
     * Provision/recover sequence (backend PR #26 self-heal + iOS PR #36
     * parity; Android PR #19 kept the link/proof, this aligns identity):
     *
     * Tenants provisioned before login are owned by the legacy device
     * id ("android-<ANDROID_ID>"), which can never match a login
     * Bearer (OWIN opaque token proving UserName + Id GUID) — sending
     * that device id as `user_id` dead-ended in HTTP 401
     * tenant_recovery_requires_login even when signed in (iOS 187).
     *
     * Signed in (login token stored):
     * 1. `user_id` is the LOGIN identity (profile userId/e-mail), or
     *    omitted when unknown so the backend derives the owner from
     *    the verified Bearer — never the device id, and a caller-
     *    supplied device id is ignored. Bearer + stored tenant
     *    x-api-key (ownership proof) are sent; the shared app Api-Key
     *    is deliberately NOT sent, so an expired session gets a plain
     *    friendly 401 (link kept, sign in again) instead of silently
     *    creating an orphan ownerless tenant via the shared key.
     *    Backend PR #26 then self-heals: relinks the stale tenant
     *    only on Stripe/account proof, else a fresh login tenant.
     * 2. On HTTP 401 `tenant_recovery_requires_login` only, retry
     *    provision ONCE with no `user_id`, carrying the old link as
     *    `recovery_tenant_id` / `recovery_api_key` ownership proof
     *    (when a link exists) plus the x-api-key header. If that is
     *    rejected 400 (backend build that does not know the recovery
     *    fields), retry plain with no user_id and no recovery fields.
     *
     * Guest (no login token): legacy behaviour unchanged — shared
     * app Api-Key + device `user_id` + stored x-api-key proof.
     *
     * The stored link/cache are never cleared before or on failure;
     * provision overwrites the link only on success, so an expired
     * session keeps the tenant/subscription for the next sign-in.
     */
    private fun provisionInternal(
        context: Context,
        userId: String?,
        businessName: String?,
        ownerName: String?,
        phone: String?,
        expectedSessionGeneration: Long = currentSessionGeneration(context),
        isSessionRecovery: Boolean = false
    ): TenantInfo {
        synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session ended before tenant provisioning.")
            }
        }
        val token = loginToken(context)
        val storedTenantId = getTenantId(context)?.takeIf { it.isNotBlank() }
        val storedApiKey = getApiKey(context)?.takeIf { it.isNotBlank() }
        val baseBody = mutableMapOf<String, Any>(
            "business_name" to (businessName ?: "ServiceApp"),
            "owner_name" to (ownerName ?: ""),
            "phone" to (phone ?: ""),
            "language" to primaryLanguage(context),
            "country" to deviceCountry()
        )
        if (token == null) {
            val body = baseBody.toMutableMap()
            (userId?.takeIf { it.isNotBlank() } ?: deviceOwnerId(context))
                ?.let { body["user_id"] = it }
            return executeProvision(
                context, body, token = null,
                includeAppApiKey = true,
                tenantApiKey = storedApiKey,
                expectedSessionGeneration = expectedSessionGeneration,
                isNewAuthenticatedSession = !isSessionRecovery
            )
        }
        val deviceId = deviceOwnerId(context)
        val identity = userId?.takeIf { it.isNotBlank() && it != deviceId }
            ?: loginIdentity(context)
        val body = baseBody.toMutableMap()
        if (identity != null) body["user_id"] = identity
        try {
            return executeProvision(
                context, body, token,
                includeAppApiKey = false,
                tenantApiKey = storedApiKey,
                expectedSessionGeneration = expectedSessionGeneration,
                isNewAuthenticatedSession = !isSessionRecovery
            )
        } catch (e: HttpException) {
            if (e.code != 401 || e.errorCode != "tenant_recovery_requires_login") throw e
            // Stale tenant owned by the old device identity: retry once
            // with no user_id so the backend links/creates the tenant
            // for the verified Bearer, offering the old link as proof.
            val retryBody = baseBody.toMutableMap()
            if (storedTenantId != null && storedApiKey != null) {
                retryBody["recovery_tenant_id"] = storedTenantId
                retryBody["recovery_api_key"] = storedApiKey
            }
            return try {
                executeProvision(
                    context, retryBody, token,
                    includeAppApiKey = false,
                    tenantApiKey = storedApiKey,
                    expectedSessionGeneration = expectedSessionGeneration,
                isNewAuthenticatedSession = !isSessionRecovery
                )
            } catch (retryError: HttpException) {
                if (retryError.code != 400) throw retryError
                executeProvision(
                    context, baseBody, token,
                    includeAppApiKey = false,
                    tenantApiKey = storedApiKey,
                    expectedSessionGeneration = expectedSessionGeneration,
                isNewAuthenticatedSession = !isSessionRecovery
                )
            }
        }
    }

    /** Legacy pre-login tenant owner id for this device, if available. */
    private fun deviceOwnerId(context: Context): String? {
        val androidId = android.provider.Settings.Secure.getString(
            context.contentResolver, android.provider.Settings.Secure.ANDROID_ID
        )?.trim()
        return androidId?.takeIf { it.isNotBlank() }?.let { "android-$it" }
    }

    private fun executeProvision(
        context: Context,
        bodyMap: Map<String, Any>,
        token: String?,
        includeAppApiKey: Boolean,
        tenantApiKey: String?,
        expectedSessionGeneration: Long,
        isNewAuthenticatedSession: Boolean = true
    ): TenantInfo {
        val reqBuilder = Request.Builder()
            .url("${getBaseUrl(context)}/api/tenants/provision")
        if (includeAppApiKey) reqBuilder.header("Api-Key", APP_API_KEY)
        if (token != null) reqBuilder.header("Authorization", "Bearer $token")
        if (tenantApiKey != null) reqBuilder.header("x-api-key", tenantApiKey)
        val req = reqBuilder.post(jsonBody(gson.toJson(bodyMap))).build()

        executeWithTimeoutRetryOnce(req).use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val bodyStr = resp.body?.string() ?: throw IOException("Empty response")
            val info = gson.fromJson(bodyStr, TenantInfo::class.java)
            synchronized(sessionLifecycleLock) {
                if (currentSessionGeneration(context) != expectedSessionGeneration) {
                    throw IllegalStateException("Login session ended during tenant provisioning.")
                }
            }
            if (!info.apiKey.isNullOrBlank()) {
                link(
                    context, info.id, info.apiKey, getBaseUrl(context),
                    isNewAuthenticatedSession = isNewAuthenticatedSession,
                    expectedSessionGeneration = expectedSessionGeneration
                )
            }
            synchronized(sessionLifecycleLock) {
                if (currentSessionGeneration(context) != expectedSessionGeneration) {
                    throw IllegalStateException("Login session ended while saving tenant settings.")
                }
                info.phones.firstOrNull { it.status == "active" }?.phoneNumber?.let {
                    prefs(context).edit().putString(KEY_FORWARDING_NUMBER, it).apply()
                }
                info.config?.let {
                    prefs(context).edit().putString(KEY_CACHED_CONFIG, gson.toJson(it)).apply()
                    applyRemoteConfig(context, it)
                }
            }
            return info
        }
    }

    private fun authedRequestBuilder(context: Context, path: String): Request.Builder {
        val apiKey = getApiKey(context) ?: throw IOException("Tenant not linked")
        val builder = Request.Builder()
            .url("${getBaseUrl(context)}/$path")
            .header("Api-Key", APP_API_KEY)
            .header("x-api-key", apiKey)
        // Backend164 authorizes a tenant route by x-api-key OR by a login
        // Bearer matching the tenant owner. Sending both keeps a
        // login-owned tenant working even if the stored x-api-key is
        // stale; an expired Bearer is ignored server-side and the
        // x-api-key still authorizes a device-owned tenant.
        loginToken(context)?.let { builder.header("Authorization", "Bearer $it") }
        return builder
    }

    suspend fun getTenantInfo(context: Context): TenantInfo = withContext(Dispatchers.IO) {
        val expectedSessionGeneration = currentSessionGeneration(context)
        authedExecute(context, expectedSessionGeneration = expectedSessionGeneration) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid").get().build()
        }.use { resp -> parseTenantInfo(context, resp, expectedSessionGeneration) }
    }

    /** getTenantInfo without the 401 recovery, for provision's linked check. */
    private fun getTenantInfoInternal(
        context: Context,
        expectedSessionGeneration: Long
    ): TenantInfo {
        val tid = synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session ended while loading Receptionist settings.")
            }
            getTenantId(context) ?: throw IOException("Tenant not linked")
        }
        val req = authedRequestBuilder(context, "api/tenants/$tid").get().build()
        executeWithTimeoutRetryOnce(req).use { resp ->
            return parseTenantInfo(context, resp, expectedSessionGeneration)
        }
    }

    private fun parseTenantInfo(
        context: Context,
        resp: Response,
        expectedSessionGeneration: Long
    ): TenantInfo {
        if (!resp.isSuccessful) throw httpError(resp)
        val info = gson.fromJson(resp.body?.string(), TenantInfo::class.java)
        synchronized(sessionLifecycleLock) {
            if (currentSessionGeneration(context) != expectedSessionGeneration) {
                throw IllegalStateException("Login session ended while loading Receptionist settings.")
            }
            info.phones.firstOrNull { it.status == "active" }?.phoneNumber?.let {
                prefs(context).edit().putString(KEY_FORWARDING_NUMBER, it).apply()
            }
            info.config?.let {
                prefs(context).edit().putString(KEY_CACHED_CONFIG, gson.toJson(it)).apply()
                applyRemoteConfig(context, it)
            }
        }
        return info
    }

    suspend fun saveConfig(context: Context, config: ReceptionistConfig) = withContext(Dispatchers.IO) {
        val expectedSessionGeneration = currentSessionGeneration(context)
        authedExecute(context, expectedSessionGeneration = expectedSessionGeneration) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/config")
                .put(jsonBody(gson.toJson(config))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            synchronized(sessionLifecycleLock) {
                if (currentSessionGeneration(context) != expectedSessionGeneration) {
                    throw IllegalStateException("Login session ended while saving Receptionist settings.")
                }
                applyRemoteConfig(context, config)
                prefs(context).edit().putString(KEY_CACHED_CONFIG, gson.toJson(config)).apply()
            }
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

    data class PixSession(
        @SerializedName("paymentIntentId") val paymentIntentId: String,
        val status: String,
        @SerializedName("pixCode") val pixCode: String,
        @SerializedName("qrImageUrl") val qrImageUrl: String? = null,
        @SerializedName("expiresAt") val expiresAt: Long? = null
    )

    data class NativeSubscription(
        val customerId: String,
        val ephemeralKeySecret: String? = null,
        val paymentIntentClientSecret: String? = null,
        val subscriptionId: String,
        val status: String? = null
    )

    data class VerifyPaymentResult(
        val status: String,
        val plan: String? = null
    )

    /** Native Stripe PaymentSheet subscription, matching iOS subscribeNative(). */
    suspend fun createNativeSubscription(
        context: Context, plan: Plan, email: String? = null
    ): NativeSubscription = withContext(Dispatchers.IO) {
        val body = mapOf(
            "plan" to plan.id,
            "email" to (email ?: ""),
            "country" to deviceCountry()
        )
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/subscribe-native")
                .post(jsonBody(gson.toJson(body))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            gson.fromJson(resp.body?.string(), NativeSubscription::class.java)
                ?: throw IOException("Missing native subscription response")
        }
    }

    /** One-time Brazilian PIX QR payment, matching the current iOS ReceptionistAPI. */
    suspend fun createReceptionistPix(
        context: Context, plan: Plan, payerName: String, payerEmail: String, taxId: String
    ): PixSession = withContext(Dispatchers.IO) {
        if (!deviceCountry().equals("BR", ignoreCase = true)) {
            throw IOException("PIX is available only in Brazil")
        }
        val body = mapOf(
            "plan" to plan.id,
            "payerName" to payerName.trim(),
            "payerEmail" to payerEmail.trim(),
            "taxId" to taxId.filter { it.isDigit() }
        )
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/pix")
                .post(jsonBody(gson.toJson(body))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            gson.fromJson(resp.body?.string(), PixSession::class.java)
                ?: throw IOException("Missing PIX payment response")
        }
    }

    /** Verify a card or PIX payment and activate the Receptionist plan on the shared backend. */
    suspend fun verifyReceptionistPayment(
        context: Context, paymentIntentId: String?, subscriptionId: String?, plan: Plan
    ): VerifyPaymentResult = withContext(Dispatchers.IO) {
        val body = mapOf(
            "paymentIntentId" to paymentIntentId,
            "subscriptionId" to subscriptionId,
            "plan" to plan.id
        )
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/billing/verify")
                .post(jsonBody(gson.toJson(body))).build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            gson.fromJson(resp.body?.string(), VerifyPaymentResult::class.java)
                ?: throw IOException("Missing payment verification response")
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

    /** Load the backend-curated Gemini voice catalog used by iOS. */
    suspend fun listVoices(context: Context): List<VoiceOption> = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/voices").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val type = object : TypeToken<List<VoiceOption>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    /** Confirm that Twilio has received a forwarded test call since the supplied time. */
    suspend fun verifyForwarding(context: Context, sinceMillis: Long): Boolean = withContext(Dispatchers.IO) {
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date(sinceMillis))
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/forwarding/verify?since=${android.net.Uri.encode(iso)}")
                .get().build()
        }.use { resp ->
            if (!resp.isSuccessful) return@withContext false
            gson.fromJson(resp.body?.string(), ForwardingVerification::class.java)?.verified == true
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

    /** Google Calendar OAuth URL (same endpoint and contract as iOS). */
    suspend fun googleCalendarAuthUrl(context: Context): String = withContext(Dispatchers.IO) {
        authedExecute(context) { tid ->
            authedRequestBuilder(context, "api/tenants/$tid/calendar/google/url").get().build()
        }.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val payload = gson.fromJson(resp.body?.string(), Map::class.java)
            val url = payload["url"] as? String ?: throw IOException("Missing Google Calendar authorization URL")
            val parsed = URI(url)
            if (parsed.scheme != "https" || parsed.host.isNullOrBlank()) {
                throw IOException("Invalid Google Calendar authorization URL")
            }
            url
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

    /**
     * Keep the AI Receptionist tenant push subscription in sync with FCM.
     * Each request is tied to a per-tenant generation. Logout increments that
     * generation before fetching the token, invalidating callbacks not yet sent.
     * Registration and removal share one mutex so a POST already in flight
     * always completes before the matching logout DELETE.
     */
    fun registerCurrentFcmToken(context: Context) {
        val appContext = context.applicationContext
        val tenantId = getTenantId(appContext)?.takeIf { it.isNotBlank() } ?: return
        // Check the logout tombstone and allocate the registration epoch as one
        // atomic transition; otherwise logout can be overtaken between the two.
        val epoch = synchronized(pushTokenEpochLock) {
            if (isFcmLogoutPending(appContext, tenantId)) return
            bumpPushTokenEpoch(appContext, tenantId)
        }
        try {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            registerFcmTokenForSession(appContext, tenantId, epoch, task.result)
                        } catch (_: Exception) {
                            // A later provisioning/settings refresh or token rotation retries.
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // FCM may be unavailable on this device; don't block provisioning.
        }
    }

    private fun currentPushTokenEpoch(context: Context, tenantId: String): Long =
        fcmPrefs(context).getLong(KEY_FCM_EPOCH_PREFIX + tenantId, 0L)

    private fun isFcmLogoutPending(context: Context, tenantId: String): Boolean =
        fcmPrefs(context).getBoolean(KEY_FCM_LOGOUT_PENDING_PREFIX + tenantId, false)

    /** Detect a Receptionist logout interrupted before the app token was cleared. */
    /**
     * An explicit successful login may reuse the same access token. Clear only the
     * startup-detection identity; keep the cleanup record so link() can serialize
     * tenant activation behind any in-flight cleanup attempt.
     */
    fun clearLogoutBearerForExplicitLogin(context: Context) {
        synchronized(sessionLifecycleLock) {
            synchronized(pushTokenEpochLock) {
                val lifecycle = fcmPrefs(context)
                val editor = lifecycle.edit()
                lifecycle.all.keys
                    .filter { it.startsWith(KEY_FCM_LOGOUT_BEARER_PREFIX) }
                    .forEach { editor.remove(it) }
                check(editor.commit()) { "Unable to clear prior logout identity for explicit login" }
            }
        }
    }

    /** Clear the local logout identity only after the account token is gone. */
    fun clearLogoutBearerAfterLocalTokenRemoval(context: Context) {
        if (loginToken(context) != null) return
        synchronized(sessionLifecycleLock) {
            synchronized(pushTokenEpochLock) {
                val lifecycle = fcmPrefs(context)
                val editor = lifecycle.edit()
                lifecycle.all.keys
                    .filter { it.startsWith(KEY_FCM_LOGOUT_BEARER_PREFIX) }
                    .forEach { editor.remove(it) }
                check(editor.commit()) { "Unable to clear completed Receptionist logout identity" }
            }
        }
    }

    fun hasPendingLogoutForCurrentTenant(context: Context): Boolean {
        val activeToken = loginToken(context) ?: return false
        val lifecycle = fcmPrefs(context)
        val pendingTenantIds = lifecycle.all.keys
            .filter { it.startsWith(KEY_FCM_LOGOUT_PENDING_PREFIX) }
            .map { it.removePrefix(KEY_FCM_LOGOUT_PENDING_PREFIX) }
        return pendingTenantIds.any { tenantId ->
            val pending = lifecycle.getBoolean(KEY_FCM_LOGOUT_PENDING_PREFIX + tenantId, false)
            val logoutBearer = lifecycle.getString(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId, null)
            pending && !logoutBearer.isNullOrBlank() && logoutBearer == activeToken
        }
    }

    private fun bumpPushTokenEpoch(context: Context, tenantId: String): Long =
        synchronized(pushTokenEpochLock) {
            val preferences = fcmPrefs(context)
            val key = KEY_FCM_EPOCH_PREFIX + tenantId
            val next = preferences.getLong(key, 0L) + 1L
            check(preferences.edit().putLong(key, next).commit()) {
                "Unable to persist FCM registration epoch"
            }
            next
        }

    private suspend fun registerFcmTokenForSession(
        context: Context,
        tenantId: String,
        epoch: Long,
        fcmToken: String
    ) = withContext(Dispatchers.IO) {
        tenantPushTokenMutex.withLock {
            if (getTenantId(context) != tenantId || currentPushTokenEpoch(context, tenantId) != epoch) {
                return@withLock
            }
            val body = gson.toJson(mapOf("token" to fcmToken, "platform" to "android"))
            authedExecute(context, allowStaleRecovery = false) { tid ->
                if (tid != tenantId) throw IllegalStateException("Receptionist tenant changed during token registration.")
                authedRequestBuilder(context, "api/tenants/$tid/push-token")
                    .post(jsonBody(body)).build()
            }.use { response ->
                if (!response.isSuccessful) throw httpError(response)
                // Serialize this write with clearOnLogout(). If logout snapshots
                // preferences before this POST completes, the confirmed token must
                // still be retained for the queued DELETE (which waits on this mutex).
                synchronized(sessionLifecycleLock) {
                    fcmPrefs(context).edit()
                        .putString(KEY_FCM_REGISTERED_TOKEN_PREFIX + tenantId, fcmToken)
                        .apply()
                }
            }
        }
    }

    /**
     * Fire-and-forget tenant token cleanup. The tenant credentials and token
     * generation are captured before local logout clears them. A newer login
     * for the same tenant advances the generation and safely supersedes this
     * old cleanup instead of deleting the new session's registration.
     */
    fun unregisterCurrentFcmToken(context: Context) {
        val appContext = context.applicationContext
        var tenantToSchedule: String? = null
        synchronized(sessionLifecycleLock) {
            // Capture the active link and its last server-confirmed token inside the
            // same lifecycle lock used by link() and clearOnLogout(). A concurrent
            // recovery therefore cannot replace the tenant between snapshot and epoch.
            val tenantId = getTenantId(appContext)?.takeIf { it.isNotBlank() }
            val tenantKey = getApiKey(appContext)?.takeIf { it.isNotBlank() }
            val lifecycle = fcmPrefs(appContext)
            if (tenantId == null || tenantKey == null) {
                val nextGeneration = currentSessionGeneration(appContext) + 1L
                val editor = lifecycle.edit().putLong(KEY_SESSION_GENERATION, nextGeneration)
                if (tenantId != null) {
                    // Even an incomplete link must leave a durable tombstone and
                    // session identity so startup can finish logout after process death.
                    val nextEpoch = currentPushTokenEpoch(appContext, tenantId) + 1L
                    editor
                        .putLong(KEY_FCM_EPOCH_PREFIX + tenantId, nextEpoch)
                        .putBoolean(KEY_FCM_LOGOUT_PENDING_PREFIX + tenantId, true)
                        .putString(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId, loginToken(appContext))
                }
                check(editor.commit()) {
                    "Unable to persist Receptionist logout generation"
                }
                return
            }
            synchronized(pushTokenEpochLock) {
                val nextEpoch = currentPushTokenEpoch(appContext, tenantId) + 1L
                val nextSessionGeneration = currentSessionGeneration(appContext) + 1L
                val registeredToken = lifecycle
                    .getString(KEY_FCM_REGISTERED_TOKEN_PREFIX + tenantId, null)
                    ?.takeIf { it.isNotBlank() }
                val bearer = loginToken(appContext)
                val persisted = lifecycle.edit()
                    .putLong(KEY_FCM_EPOCH_PREFIX + tenantId, nextEpoch)
                    .putLong(KEY_SESSION_GENERATION, nextSessionGeneration)
                    .putBoolean(KEY_FCM_LOGOUT_PENDING_PREFIX + tenantId, true)
                    .putString(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId, bearer)
                    .putBoolean(KEY_FCM_CLEANUP_PENDING_PREFIX + tenantId, true)
                    .putString(KEY_FCM_CLEANUP_API_KEY_PREFIX + tenantId, tenantKey)
                    .putString(KEY_FCM_CLEANUP_BEARER_PREFIX + tenantId, bearer)
                    .putString(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId, registeredToken)
                    .putLong(KEY_FCM_CLEANUP_EPOCH_PREFIX + tenantId, nextEpoch)
                    .commit()
                check(persisted) { "Unable to persist FCM cleanup and logout generation" }
                tenantToSchedule = tenantId
            }
        }
        tenantToSchedule?.let { schedulePendingFcmUnregistration(appContext, it) }
    }

    /** Enqueue cleanup from its isolated record, even after the active link is cleared. */
    fun schedulePendingFcmUnregistration(context: Context) {
        val appContext = context.applicationContext
        migrateLegacyPendingFcmUnregistrations(appContext)
        val tenantIds = fcmPrefs(appContext).all.keys
            .filter { it.startsWith(KEY_FCM_CLEANUP_PENDING_PREFIX) }
            .map { it.removePrefix(KEY_FCM_CLEANUP_PENDING_PREFIX) }
        tenantIds.forEach { schedulePendingFcmUnregistration(appContext, it) }
    }

    /**
     * Upgrade bridge for installations that wrote the old logout tombstone before
     * immutable cleanup records existed. Older versions intentionally retained the
     * tenant link while that tombstone was pending, so migrate it before any login
     * can replace the active link.
     */
    private fun migrateLegacyPendingFcmUnregistrations(context: Context) {
        synchronized(sessionLifecycleLock) {
            val lifecycle = fcmPrefs(context)
            val ordinary = prefs(context)
            val activeTenantId = lifecycle.getString(KEY_TENANT_ID, null)?.takeIf { it.isNotBlank() }
                ?: return
            val legacyPendingKey = KEY_FCM_LOGOUT_PENDING_PREFIX + activeTenantId
            if (!lifecycle.getBoolean(legacyPendingKey, false)) return

            val epoch = currentPushTokenEpoch(context, activeTenantId)
            val cleanupPendingKey = KEY_FCM_CLEANUP_PENDING_PREFIX + activeTenantId
            val cleanupEpochKey = KEY_FCM_CLEANUP_EPOCH_PREFIX + activeTenantId
            val migratedEpochKey = KEY_FCM_MIGRATED_EPOCH_PREFIX + activeTenantId
            val alreadyMigrated = lifecycle.getLong(migratedEpochKey, -1L) == epoch
            val cleanupAlreadyRecorded = lifecycle.getBoolean(cleanupPendingKey, false) &&
                lifecycle.getLong(cleanupEpochKey, -1L) == epoch

            if (!alreadyMigrated && !cleanupAlreadyRecorded) {
                val tenantKey = lifecycle.getString(KEY_API_KEY, null)?.takeIf { it.isNotBlank() }
                val token = lifecycle.getString(KEY_FCM_REGISTERED_TOKEN_PREFIX + activeTenantId, null)
                    ?.takeIf { it.isNotBlank() }
                val bearer = loginToken(context)
                val editor = lifecycle.edit()
                    .putBoolean(KEY_ACTIVE_LINK_INVALIDATED, true)
                    .putLong(migratedEpochKey, epoch)
                    .putString(KEY_FCM_LOGOUT_BEARER_PREFIX + activeTenantId, loginToken(context))
                if (tenantKey != null) {
                    editor
                        .putBoolean(cleanupPendingKey, true)
                        .putString(KEY_FCM_CLEANUP_API_KEY_PREFIX + activeTenantId, tenantKey)
                        .putString(KEY_FCM_CLEANUP_BEARER_PREFIX + activeTenantId, bearer)
                        .putString(KEY_FCM_CLEANUP_TOKEN_PREFIX + activeTenantId, token)
                        .putLong(cleanupEpochKey, epoch)
                }
                check(editor.commit()) {
                    "Unable to durably migrate legacy Receptionist logout state"
                }
            } else {
                val editor = lifecycle.edit()
                    .putBoolean(KEY_ACTIVE_LINK_INVALIDATED, true)
                if (!alreadyMigrated) editor.putLong(migratedEpochKey, epoch)
                if (lifecycle.getString(KEY_FCM_LOGOUT_BEARER_PREFIX + activeTenantId, null).isNullOrBlank()) {
                    editor.putString(
                        KEY_FCM_LOGOUT_BEARER_PREFIX + activeTenantId,
                        lifecycle.getString(KEY_FCM_CLEANUP_BEARER_PREFIX + activeTenantId, null)
                    )
                }
                check(editor.commit()) {
                    "Unable to finalize legacy Receptionist logout migration"
                }
            }

            // Always remove the legacy active link, including when a cleanup record
            // already exists or migration was completed before process death.
            check(ordinary.edit().clear().commit()) {
                "Unable to retire legacy Receptionist account settings"
            }
        }
    }

    private fun schedulePendingFcmUnregistration(context: Context, tenantId: String) {
        val appContext = context.applicationContext
        val p = fcmPrefs(appContext)
        if (!p.getBoolean(KEY_FCM_CLEANUP_PENDING_PREFIX + tenantId, false)) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val cleanupEpoch = p.getLong(KEY_FCM_CLEANUP_EPOCH_PREFIX + tenantId, -1L)
        if (cleanupEpoch < 0L) return
        val request = OneTimeWorkRequestBuilder<ReceptionistFcmUnregisterWorker>()
            .setInputData(androidx.work.workDataOf(FCM_UNREGISTER_TENANT_INPUT to tenantId))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // Each logout epoch has an independent chain. KEEP deduplicates cold-start
        // scheduling without making a new logout wait behind an old chain's backoff.
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            FCM_UNREGISTER_WORK_PREFIX + tenantId + "_" + cleanupEpoch,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    /** Called by the persistent worker. Returns false only for retryable failures. */
    suspend fun retryPendingFcmUnregistration(context: Context, tenantId: String): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val p = fcmPrefs(appContext)
        val pendingKey = KEY_FCM_CLEANUP_PENDING_PREFIX + tenantId
        if (!p.getBoolean(pendingKey, false)) return@withContext true

        tenantPushTokenMutex.withLock {
            if (!p.getBoolean(pendingKey, false)) return@withLock true

            // Re-read the current record after acquiring the same mutex used by
            // registration. This prevents a worker waiting behind a newer logout
            // from acting on an obsolete epoch or deleting the newer record.
            val cleanupEpoch = synchronized(pushTokenEpochLock) {
                if (!p.getBoolean(pendingKey, false)) return@synchronized null
                p.getLong(KEY_FCM_CLEANUP_EPOCH_PREFIX + tenantId, -1L)
            } ?: return@withLock true
            val tenantKey = p.getString(KEY_FCM_CLEANUP_API_KEY_PREFIX + tenantId, null)
                ?.takeIf { it.isNotBlank() }
            // App startup may schedule this worker after a process died between
            // persisting logout intent and clearing the account token. Do not send
            // DELETE while the exact session that requested logout is still active.
            // A different/new login may proceed, but link() waits on this same mutex
            // before activating a tenant, so old cleanup finishes first.
            val cleanupBearer = p.getString(KEY_FCM_CLEANUP_BEARER_PREFIX + tenantId, null)
                ?.takeIf { it.isNotBlank() }
            val logoutBearer = p.getString(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId, null)
                ?.takeIf { it.isNotBlank() }
            val activeLoginToken = loginToken(appContext)
            if (activeLoginToken != null && activeLoginToken == logoutBearer) {
                Timber.d("Deferring Receptionist FCM cleanup until the logging-out session is cleared")
                return@withLock false
            }
            if (tenantKey == null) {
                Timber.w("Retiring unusable FCM cleanup record without tenant credentials")
                return@withLock clearFcmCleanupRecord(appContext, tenantId, cleanupEpoch)
            }

            val currentEpoch = synchronized(pushTokenEpochLock) {
                currentPushTokenEpoch(appContext, tenantId)
            }
            if (currentEpoch != cleanupEpoch) {
                // A new authenticated link owns this tenant now. Retire only the
                // stale cleanup record; leave the active logout marker and token
                // state for the new link transition to reconcile.
                return@withLock clearFcmCleanupRecord(appContext, tenantId, cleanupEpoch)
            }

            // Registration POSTs share this mutex. Read the last server-confirmed
            // token now, after any in-flight POST has completed, before falling back
            // to the immutable logout snapshot or Firebase's current token.
            val registeredToken = p.getString(KEY_FCM_REGISTERED_TOKEN_PREFIX + tenantId, null)
                ?.takeIf { it.isNotBlank() }
                ?: p.getString(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId, null)
                    ?.takeIf { it.isNotBlank() }
                ?: try {
                    com.google.android.gms.tasks.Tasks.await(
                        FirebaseMessaging.getInstance().token, 15, TimeUnit.SECONDS
                    ).takeIf { it.isNotBlank() }
                } catch (_: Exception) { null } ?: return@withLock false

            // DELETE is allowed only after the exact token has been durably pinned.
            // Commit on every attempt. SharedPreferences updates its in-memory
            // view even when commit() fails, so equality alone is not proof that the
            // token snapshot reached disk in an earlier attempt.
            val tokenPersisted = synchronized(pushTokenEpochLock) {
                // A newer logout may have replaced this record while Firebase token
                // retrieval was suspended. Never write into a replacement epoch.
                if (!p.getBoolean(pendingKey, false) ||
                    p.getLong(KEY_FCM_CLEANUP_EPOCH_PREFIX + tenantId, -1L) != cleanupEpoch) {
                    return@synchronized null
                }
                p.edit()
                    .putString(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId, registeredToken)
                    .commit()
            } ?: return@withLock true
            if (!tokenPersisted) {
                Timber.e("Unable to persist FCM cleanup token; postponing DELETE")
                return@withLock false
            }

            val body = gson.toJson(mapOf("token" to registeredToken, "platform" to "android"))
            val bearer = cleanupBearer
            val request = Request.Builder()
                .url("$PRODUCTION_BASE_URL/api/tenants/$tenantId/push-token")
                .header("Api-Key", APP_API_KEY)
                .header("x-api-key", tenantKey)
                .apply { bearer?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
                .delete(jsonBody(body))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful || response.code == 404 -> Unit
                        isTerminalFcmCleanupStatus(response.code) -> {
                            // Client errors are terminal: replaying an unchanged request
                            // cannot repair it. In particular, HTTP 405 confirms that the
                            // current API contract does not expose this DELETE route.
                            Timber.w("Stopping FCM cleanup retries after terminal HTTP %s", response.code)
                            return@withLock clearFcmCleanupRecord(appContext, tenantId, cleanupEpoch)
                        }
                        else -> return@withLock false
                    }
                }

                // Retire only the matching record. Do not clear the logout tombstone
                // or registered-token key here: a late Firebase callback must not
                // be able to revive the logged-out tenant; link() clears the marker
                // only when a new authenticated link is established.
                clearFcmCleanupRecord(appContext, tenantId, cleanupEpoch)
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun clearFcmCleanupRecord(context: Context, tenantId: String, expectedEpoch: Long): Boolean =
        synchronized(pushTokenEpochLock) {
            val lifecycle = fcmPrefs(context)
            val pendingKey = KEY_FCM_CLEANUP_PENDING_PREFIX + tenantId
            val epochKey = KEY_FCM_CLEANUP_EPOCH_PREFIX + tenantId
            if (!isMatchingFcmCleanupEpoch(
                    lifecycle.getBoolean(pendingKey, false),
                    lifecycle.getLong(epochKey, -1L),
                    expectedEpoch
                )) {
                return@synchronized true
            }
            val apiKey = lifecycle.getString(KEY_FCM_CLEANUP_API_KEY_PREFIX + tenantId, null)
            val bearer = lifecycle.getString(KEY_FCM_CLEANUP_BEARER_PREFIX + tenantId, null)
            val token = lifecycle.getString(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId, null)
            val retired = lifecycle.edit()
                .remove(pendingKey)
                .remove(KEY_FCM_CLEANUP_API_KEY_PREFIX + tenantId)
                .remove(KEY_FCM_CLEANUP_BEARER_PREFIX + tenantId)
                .remove(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId)
                .remove(KEY_FCM_LOGOUT_BEARER_PREFIX + tenantId)
                .remove(epochKey)
                .commit()
            if (!retired) {
                // SharedPreferences can update memory even when commit() fails.
                // Restore the exact record in memory so WorkManager can retry.
                lifecycle.edit()
                    .putBoolean(pendingKey, true)
                    .putString(KEY_FCM_CLEANUP_API_KEY_PREFIX + tenantId, apiKey)
                    .putString(KEY_FCM_CLEANUP_BEARER_PREFIX + tenantId, bearer)
                    .putString(KEY_FCM_CLEANUP_TOKEN_PREFIX + tenantId, token)
                    .putLong(epochKey, expectedEpoch)
                    .apply()
            }
            retired
        }

}

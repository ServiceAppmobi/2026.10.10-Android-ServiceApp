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
import java.io.IOException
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

    val curatedVoices = listOf(
        VoiceChoice("Aoede", "Sofia (Warm)"),
        VoiceChoice("Kore", "Clara (Pro)"),
        VoiceChoice("Leda", "Elena (Friendly)"),
        VoiceChoice("Zephyr", "Maya (Calm)"),
        VoiceChoice("Puck", "Lucas (Upbeat)"),
        VoiceChoice("Charon", "Mateo (Deep)")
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
        @SerializedName("voice_language") var voiceLanguage: String? = "pt-BR",
        @SerializedName("speaking_style") var speakingStyle: String? = "warm_natural",
        @SerializedName("mode") var mode: String? = "manual",
        @SerializedName("ring_delay_seconds") var ringDelaySeconds: Int? = 15,
        @SerializedName("visit_duration_minutes") var visitDurationMinutes: Int? = 60,
        @SerializedName("accepted_languages") var acceptedLanguages: String? = "pt,es,en",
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

    data class Plan(
        val id: String = "",
        val name: String = "",
        @SerializedName("price_brl") val priceBrl: Int = 0,
        val minutes: Int = 0
    )

    data class Usage(
        val allowed: Boolean = true,
        val reason: String? = null,
        val plan: String? = "free",
        @SerializedName("minutes_used") val minutesUsed: Int = 0,
        @SerializedName("minutes_left") val minutesLeft: Int = 15,
        val upgraded: Boolean = false,
        @SerializedName("payment_failed") val paymentFailed: Boolean = false
    )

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

    fun getGreeting(context: Context): String =
        prefs(context).getString(
            KEY_GREETING,
            "Hello, thank you for calling ServiceApp. How can I help you today?"
        ) ?: "Hello, thank you for calling ServiceApp. How can I help you today?"

    fun setGreeting(context: Context, greeting: String) {
        prefs(context).edit().putString(KEY_GREETING, greeting).apply()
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

    fun getAcceptedLanguages(context: Context): String =
        prefs(context).getString(KEY_LANGUAGES, "pt,es,en") ?: "pt,es,en"

    fun setAcceptedLanguages(context: Context, langs: String) {
        prefs(context).edit().putString(KEY_LANGUAGES, langs).apply()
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
        val primaryLang = when {
            langs.startsWith("es") -> "es-ES"
            langs.startsWith("en") -> "en-US"
            langs.startsWith("pl") -> "pl-PL"
            else -> "pt-BR"
        }
        return ReceptionistConfig(
            businessName = "ServiceApp",
            receptionistName = "Sofia",
            greetingStyle = "company",
            greetingText = getGreeting(context),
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
        cfg.greetingText?.takeIf { it.isNotBlank() }?.let { setGreeting(context, it) }
        cfg.hoursText?.takeIf { it.isNotBlank() }?.let { setWorkHours(context, it) }
        cfg.transferNumber?.let { setTransferPhone(context, it) }
        cfg.ringDelaySeconds?.takeIf { it > 0 }?.let { setRingDelay(context, it) }
        cfg.visitDurationMinutes?.takeIf { it > 0 }?.let { setVisitDuration(context, it) }
        cfg.acceptedLanguages?.takeIf { it.isNotBlank() }?.let { setAcceptedLanguages(context, it) }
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
            return@withContext getTenantInfo(context)
        }
        val bodyMap = mapOf(
            "user_id" to (userId ?: "android-${android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)}"),
            "business_name" to (businessName ?: "ServiceApp"),
            "owner_name" to (ownerName ?: ""),
            "phone" to (phone ?: ""),
            "language" to java.util.Locale.getDefault().language
        )
        val req = Request.Builder()
            .url("${getBaseUrl(context)}/api/tenants/provision")
            .header("Api-Key", APP_API_KEY)
            .post(jsonBody(gson.toJson(bodyMap)))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Provision failed: HTTP ${resp.code}")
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
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val info = gson.fromJson(resp.body?.string(), TenantInfo::class.java)
            info.phones.firstOrNull { it.status == "active" }?.phoneNumber?.let {
                prefs(context).edit().putString(KEY_FORWARDING_NUMBER, it).apply()
            }
            info.config?.let { applyRemoteConfig(context, it) }
            info
        }
    }

    suspend fun saveConfig(context: Context, config: ReceptionistConfig) = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/config")
            .put(jsonBody(gson.toJson(config)))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Save config failed: HTTP ${resp.code}")
        }
    }

    suspend fun listCalls(context: Context): List<CallRecord> = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: return@withContext emptyList()
        val req = authedRequestBuilder(context, "api/tenants/$tid/calls").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val type = object : TypeToken<List<CallRecord>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    suspend fun updateCallStatus(context: Context, callId: String, status: String) = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/calls/$callId")
            .patch(jsonBody(gson.toJson(mapOf("status" to status))))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
        }
    }

    suspend fun listBookings(context: Context): List<BookingRecord> = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: return@withContext emptyList()
        val req = authedRequestBuilder(context, "api/tenants/$tid/bookings").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val type = object : TypeToken<List<BookingRecord>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    suspend fun getUsage(context: Context): Usage = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/billing/usage").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            gson.fromJson(resp.body?.string(), Usage::class.java)
        }
    }

    suspend fun listPlans(context: Context): List<Plan> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${getBaseUrl(context)}/api/billing/plans")
            .header("Api-Key", APP_API_KEY)
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val type = object : TypeToken<List<Plan>>() {}.type
            gson.fromJson(resp.body?.string(), type) ?: emptyList()
        }
    }

    /** Stripe hosted Checkout URL for a Receptionist plan (activation via webhook/verify). */
    suspend fun checkoutUrl(context: Context, plan: String): String = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/billing/checkout")
            .post(jsonBody(gson.toJson(mapOf("plan" to plan)))).build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val obj = gson.fromJson(resp.body?.string(), Map::class.java)
            obj["url"] as? String ?: throw IOException("Missing checkout url")
        }
    }

    suspend fun getForwarding(context: Context): ForwardingPayload = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/forwarding").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val payload = gson.fromJson(resp.body?.string(), ForwardingPayload::class.java)
            prefs(context).edit().putString(KEY_FORWARDING_NUMBER, payload.forwardingNumber).apply()
            payload
        }
    }

    suspend fun requestLiveToken(context: Context): LiveTokenResponse = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
        val req = authedRequestBuilder(context, "api/tenants/$tid/live-token")
            .post(jsonBody("{}"))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Live token failed: HTTP ${resp.code}")
            gson.fromJson(resp.body?.string(), LiveTokenResponse::class.java)
        }
    }

    suspend fun fetchVoicePreviewWav(context: Context, voiceName: String, language: String, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val tid = getTenantId(context) ?: throw IOException("Tenant not linked")
            val body = gson.toJson(mapOf("voice_name" to voiceName, "language" to language, "text" to text))
            val req = authedRequestBuilder(context, "api/tenants/$tid/voice-preview")
                .post(jsonBody(body))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Voice preview failed: HTTP ${resp.code}")
                resp.body?.bytes() ?: throw IOException("Empty WAV response")
            }
        }

    suspend fun registerFcmToken(context: Context, fcmToken: String) = withContext(Dispatchers.IO) {
        val tid = getTenantId(context) ?: return@withContext
        val body = gson.toJson(mapOf("token" to fcmToken, "platform" to "android"))
        val req = authedRequestBuilder(context, "api/tenants/$tid/push-token")
            .post(jsonBody(body))
            .build()
        httpClient.newCall(req).execute().close()
    }
}

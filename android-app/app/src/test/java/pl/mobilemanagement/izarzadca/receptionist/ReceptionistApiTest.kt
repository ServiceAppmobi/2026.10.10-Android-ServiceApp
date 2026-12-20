package pl.mobilemanagement.izarzadca.receptionist

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import pl.mobilemanagement.izarzadca.tabs.orderservice.PhotosBag

class ReceptionistApiTest {

    private val gson = Gson()

    @Test
    fun configSerializesWithBackendSnakeCaseKeys() {
        val cfg = ReceptionistApi.ReceptionistConfig(
            businessName = "Acme Plumbing",
            receptionistName = "Sofia",
            voiceName = "Aoede",
            voiceLanguage = "pt-BR",
            mode = "calendar",
            ringDelaySeconds = 15,
            visitDurationMinutes = 60,
            bookingEnabled = true
        )
        val json = gson.toJson(cfg)
        assertTrue(json.contains("\"business_name\":\"Acme Plumbing\""))
        assertTrue(json.contains("\"voice_name\":\"Aoede\""))
        assertTrue(json.contains("\"voice_language\":\"pt-BR\""))
        assertTrue(json.contains("\"ring_delay_seconds\":15"))
        assertTrue(json.contains("\"booking_enabled\":true"))
    }

    @Test
    fun liveTokenDeserializesBackendPayload() {
        val payload = """
            {
              "token": "auth_tokens/abc123",
              "model": "models/gemini-4-live",
              "voice_name": "Kore",
              "voice_language": "es-ES",
              "websocket_url": "wss://generativelanguage.googleapis.com/ws/test",
              "system_instruction": "Be warm and concise.",
              "expires_at": "2026-12-11T12:00:00Z"
            }
        """.trimIndent()
        val parsed = gson.fromJson(payload, ReceptionistApi.LiveTokenResponse::class.java)
        assertEquals("auth_tokens/abc123", parsed.token)
        assertEquals("models/gemini-4-live", parsed.model)
        assertEquals("Kore", parsed.voiceName)
        assertEquals("es-ES", parsed.voiceLanguage)
        assertTrue(parsed.webSocketUrl.startsWith("wss://"))
    }

    @Test
    fun curatedVoicesContainsDefaultAoede() {
        assertTrue(ReceptionistApi.curatedVoices.any { it.id == "Aoede" })
        assertTrue(ReceptionistApi.curatedVoices.size >= 6)
    }

    @Test
    fun stringsLocalizeByLocale() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("en", "US"))
            assertEquals("I answer", ReceptionistStrings.modeManual)
            Locale.setDefault(Locale("pt", "BR"))
            assertEquals("Eu atendo", ReceptionistStrings.modeManual)
            Locale.setDefault(Locale("es", "ES"))
            assertEquals("Atiendo yo", ReceptionistStrings.modeManual)
            Locale.setDefault(Locale("pl", "PL"))
            assertEquals("Odbieram sam", ReceptionistStrings.modeManual)
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun cachedPaidUsageStaysPaidUntilPaidUntil() {
        val future = java.time.Instant.now().plusSeconds(86400).toString()
        val past = java.time.Instant.now().minusSeconds(86400).toString()
        assertTrue(ReceptionistApi.Usage(allowed = false, plan = "pro", paidUntilUtc = future).hasPaidPlan)
        assertFalse(ReceptionistApi.Usage(allowed = false, plan = "pro", paidUntilUtc = past).hasPaidPlan)
        assertFalse(ReceptionistApi.Usage(allowed = true, plan = "free").hasPaidPlan)
    }

    @Test
    fun httpExceptionCarriesStatusCode() {
        // Only 401 may clear the tenant; offline errors are not HttpException.
        assertEquals(401, ReceptionistApi.HttpException(401).code)
        assertEquals(500, ReceptionistApi.HttpException(500).code)
    }

    @Test
    fun photosBagIgnoresInvalidPosition() {
        val bag = PhotosBag()
        bag.setPhoto(3, "third.jpg")
        bag.setPhoto(0, "lost-state.jpg")
        assertEquals("third.jpg", bag.thirdPhoto)
        assertEquals(null, bag.firstPhoto)
    }

    @Test
    fun productionBaseUrlIsHttps() {
        assertTrue(ReceptionistApi.PRODUCTION_BASE_URL.startsWith("https://"))
        assertFalse(ReceptionistApi.PRODUCTION_BASE_URL.endsWith("/"))
    }

    @Test
    fun loginTokenNormalizationNeverDoublesBearerPrefix() {
        assertEquals("abc123", ReceptionistApi.normalizeLoginToken("abc123"))
        assertEquals("abc123", ReceptionistApi.normalizeLoginToken("Bearer abc123"))
        assertEquals("abc123", ReceptionistApi.normalizeLoginToken("bearer Bearer abc123"))
        assertEquals("abc123", ReceptionistApi.normalizeLoginToken("\"Bearer abc123\""))
        assertNull(ReceptionistApi.normalizeLoginToken(null))
        assertNull(ReceptionistApi.normalizeLoginToken("  "))
        assertNull(ReceptionistApi.normalizeLoginToken("Bearer "))
    }

    @Test
    fun acceptanceCheckoutParsesStripeCustomerAsObjectOrString() {
        val objectCustomer = gson.fromJson(
            """{"paymentRequired":true,"acceptanceId":"acc_1","clientSecret":"pi_secret","currency":"BRL","customer":{"id":"cus_1","ephemeralKeySecret":"ek_1"}}""",
            pl.mobilemanagement.izarzadca.tabs.myservices.common.api.ProviderOrdersApi.AcceptanceCheckoutResponse::class.java
        )
        assertEquals("acc_1", objectCustomer.resolvedAcceptanceId())
        assertEquals("pi_secret", objectCustomer.resolvedClientSecret())
        assertEquals("cus_1", objectCustomer.resolvedCustomerId())
        assertEquals("ek_1", objectCustomer.resolvedEphemeralKey())

        val stringCustomer = gson.fromJson(
            """{"paymentRequired":true,"id":"acc_2","paymentIntentClientSecret":"pi_secret_2","customer":"cus_2","ephemeralKeySecret":"ek_2"}""",
            pl.mobilemanagement.izarzadca.tabs.myservices.common.api.ProviderOrdersApi.AcceptanceCheckoutResponse::class.java
        )
        assertEquals("acc_2", stringCustomer.resolvedAcceptanceId())
        assertEquals("cus_2", stringCustomer.resolvedCustomerId())
        assertEquals("ek_2", stringCustomer.resolvedEphemeralKey())
    }

    @Test
    fun brazilianPixSessionDeserializesBackendQrPayload() {
        val parsed = gson.fromJson(
            """{"paymentIntentId":"pi_123","status":"requires_action","pixCode":"000201PIX","qrImageUrl":"https://example.com/qr.png","expiresAt":1797700000}""",
            ReceptionistApi.PixSession::class.java
        )
        assertEquals("pi_123", parsed.paymentIntentId)
        assertEquals("requires_action", parsed.status)
        assertEquals("000201PIX", parsed.pixCode)
        assertEquals("https://example.com/qr.png", parsed.qrImageUrl)
        assertEquals(1797700000L, parsed.expiresAt)
    }

    @Test
    fun backendVoiceCatalogAndForwardingVerificationDeserialize() {
        val voices = gson.fromJson(
            """[{"id":"Aoede","name":"Sofia (Aoede) — Warm & Natural","gender":"female","style":"warm","languages":["pt-BR","en-US"]}]""",
            object : com.google.gson.reflect.TypeToken<List<ReceptionistApi.VoiceOption>>() {}.type
        ) as List<ReceptionistApi.VoiceOption>
        assertEquals(1, voices.size)
        assertEquals("Aoede", voices.first().id)
        assertEquals("Sofia (Aoede) — Warm & Natural", voices.first().name)
        assertTrue(voices.first().languages.contains("pt-BR"))

        val verification = gson.fromJson(
            """{"verified":true}""",
            ReceptionistApi.ForwardingVerification::class.java
        )
        assertTrue(verification.verified)
    }

    @Test
    fun brazilianTaxIdValidationSupportsCpfAndCnpjChecksums() {
        assertEquals("52998224725", ReceptionistApi.normalizeBrazilianTaxId("529.982.247-25"))
        assertEquals("11222333000181", ReceptionistApi.normalizeBrazilianTaxId("11.222.333/0001-81"))
        assertNull(ReceptionistApi.normalizeBrazilianTaxId("111.111.111-11"))
        assertNull(ReceptionistApi.normalizeBrazilianTaxId("11.222.333/0001-80"))
    }

    @Test
    fun terminalFcmCleanupClientErrorsDoNotRetryForever() {
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(400))
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(401))
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(403))
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(405))
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(410))
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(422))
        // 404 is terminal too; the worker handles it earlier as "already unregistered".
        assertTrue(ReceptionistApi.isTerminalFcmCleanupStatus(404))
        assertFalse(ReceptionistApi.isTerminalFcmCleanupStatus(408))
        assertFalse(ReceptionistApi.isTerminalFcmCleanupStatus(425))
        assertFalse(ReceptionistApi.isTerminalFcmCleanupStatus(429))
        assertFalse(ReceptionistApi.isTerminalFcmCleanupStatus(500))
    }

    @Test
    fun cleanupRetirementRequiresTheExactPendingEpoch() {
        assertTrue(ReceptionistApi.isMatchingFcmCleanupEpoch(true, 7L, 7L))
        assertFalse(ReceptionistApi.isMatchingFcmCleanupEpoch(false, 7L, 7L))
        assertFalse(ReceptionistApi.isMatchingFcmCleanupEpoch(true, 8L, 7L))
        assertFalse(ReceptionistApi.isMatchingFcmCleanupEpoch(true, -1L, 7L))
    }

    @Test
    fun friendlyHttpMessageNeverShowsRawErrorCode() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("en", "US"))
            val auth = ReceptionistApi.friendlyHttpMessage(
                401, "tenant_recovery_requires_login", "sign_in",
                "Your sign-in has expired."
            )
            assertTrue(auth.contains("sign in again"))
            assertFalse(auth.contains("tenant_recovery_requires_login"))
            val retry = ReceptionistApi.friendlyHttpMessage(
                503, "receptionist_unavailable", "retry", null
            )
            assertTrue(retry.contains("retry"))
            assertFalse(retry.contains("receptionist_unavailable"))
            assertEquals(
                "HTTP 500",
                ReceptionistApi.friendlyHttpMessage(500, "some_code", null, "some_code")
            )
            assertEquals(
                "HTTP 400: Bad country",
                ReceptionistApi.friendlyHttpMessage(400, null, null, "Bad country")
            )
        } finally {
            Locale.setDefault(prev)
        }
    }
}

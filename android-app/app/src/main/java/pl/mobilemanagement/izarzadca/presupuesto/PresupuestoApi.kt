package pl.mobilemanagement.izarzadca.presupuesto

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import pl.mobilemanagement.izarzadca.BuildConfig
import java.io.IOException
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Android client for the Presupuesto (Presupuesto + Garantía + Manual de Uso)
 * payment endpoints, at parity with iOS. The document is only generated/sent
 * by the backend after [confirmPayment] verifies a succeeded Stripe
 * PaymentIntent; amounts always come from the backend, which resolves the
 * existing Stripe product/price (the same catalogue docs.serviceapp.mobi
 * charges through) — the app never hardcodes a price.
 *
 * Contract (base = BuildConfig.BASE_URL, i.e. ".../api/"):
 *  POST Presupuesto/CreatePaymentIntent
 *    -> server-authoritative amount and Stripe PaymentIntent.
 *  POST Presupuesto/ConfirmPayment
 *  POST Presupuesto/Archive (only after Stripe confirms succeeded)
 *  GET  Presupuesto/AllQuotes and Presupuesto/Download/{id}.
 *
 * The shared WebService has no Presupuesto/Prices route; the UI displays the
 * amount returned by CreatePaymentIntent rather than calling an invented route.
 *
 *  POST Presupuesto/CreatePaymentIntent
 *    {package:"inicio"|"completo", country, emailCompany, emailClient,
 *     document:{...}}
 *    -> {paymentIntentId, clientSecret, customerId, ephemeralKeySecret,
 *        publishableKey, amountMinor, currency, productId, priceId,
 *        displayAmount}
 *  POST Presupuesto/ConfirmPayment
 *    {paymentIntentId, package, country, emailCompany, emailClient,
 *     document:{...}}
 *    -> {paid, status, transactionId, documentSent, message}
 *
 * Field names are read case-insensitively (camelCase and PascalCase, plus
 * ephemeralKey as an alias) so the client tolerates the backend serializer.
 * The login Bearer token is sent exactly like ReceptionistApi does.
 */
object PresupuestoApi {
    private const val APP_API_KEY = "058b1cda-9f08-400b-9da7-dda747e91cd0"


    data class PriceInfo(
        val amountMinor: Long?,
        val currency: String?,
        val productId: String?,
        val priceId: String?,
        val displayAmount: String?
    ) {
        fun display(): String? =
            displayAmount?.takeIf { it.isNotBlank() } ?: formatAmount(amountMinor, currency)
    }

    data class Prices(val inicio: PriceInfo?, val completo: PriceInfo?)

    data class PaymentIntentData(
        val paymentIntentId: String?,
        val clientSecret: String,
        val customerId: String?,
        val ephemeralKeySecret: String?,
        val publishableKey: String?,
        val price: PriceInfo
    )

    data class ConfirmResult(
        val paid: Boolean,
        val status: String?,
        val transactionId: String?,
        val documentSent: Boolean,
        val message: String?
    )

    class HttpException(val code: Int, message: String) : IOException(message)

    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Stripe zero-decimal currencies relevant to the Presupuesto countries.
    private val zeroDecimalCurrencies = setOf("CLP", "PYG", "JPY", "KRW", "VND")

    fun formatAmount(amountMinor: Long?, currency: String?): String? {
        if (amountMinor == null || currency.isNullOrBlank()) return null
        val code = currency.uppercase(Locale.ROOT)
        val divisor = if (code in zeroDecimalCurrencies) 1.0 else 100.0
        return try {
            val format = NumberFormat.getCurrencyInstance(Locale("es", "ES"))
            format.currency = Currency.getInstance(code)
            format.format(amountMinor / divisor)
        } catch (_: Exception) {
            String.format(Locale.US, "%.2f %s", amountMinor / divisor, code)
        }
    }

    /**
     * The shared .NET 10 API has no Presupuesto/Prices endpoint. Match iOS:
     * show the server-confirmed amount after CreatePaymentIntent returns it.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetchPrices(context: Context, country: String): Prices =
        withContext(Dispatchers.IO) { Prices(inicio = null, completo = null) }

    suspend fun createPaymentIntent(
        context: Context,
        packageName: String,
        country: String,
        emailCompany: String,
        emailClient: String,
        document: Map<String, Any?>
    ): PaymentIntentData = withContext(Dispatchers.IO) {
        val json = post(
            context, "Presupuesto/CreatePaymentIntent",
            paymentBody(packageName, country, emailCompany, emailClient, document)
        )
        val clientSecret = json.str("clientSecret")
            ?: throw IOException("El servidor no devolvió el pago de Stripe. Inténtalo de nuevo.")
        PaymentIntentData(
            paymentIntentId = json.str("paymentIntentId") ?: clientSecret.substringBefore("_secret"),
            clientSecret = clientSecret,
            customerId = json.str("customerId"),
            ephemeralKeySecret = json.str("ephemeralKeySecret") ?: json.str("ephemeralKey"),
            publishableKey = json.str("publishableKey"),
            price = priceInfo(json) ?: PriceInfo(null, null, null, null, null)
        )
    }

    suspend fun confirmPayment(
        context: Context,
        paymentIntentId: String,
        packageName: String,
        country: String,
        emailCompany: String,
        emailClient: String,
        document: Map<String, Any?>
    ): ConfirmResult = withContext(Dispatchers.IO) {
        val json = post(
            context, "Presupuesto/ConfirmPayment",
            paymentBody(packageName, country, emailCompany, emailClient, document) +
                ("paymentIntentId" to paymentIntentId)
        )
        val status = json.str("status")
        ConfirmResult(
            paid = json.bool("paid") || status.equals("succeeded", ignoreCase = true) ||
                status.equals("paid", ignoreCase = true),
            status = status,
            transactionId = json.str("transactionId") ?: json.str("paymentIntentId") ?: paymentIntentId,
            documentSent = json.bool("documentSent") || json.bool("emailSent") || json.bool("sent"),
            message = json.str("message")
        )
    }


    /**
     * Request body with every alias the backend accepts (plan/tier/package,
     * companyEmail/emailCompany, ...), so Android, iOS and the backend
     * contract stay interchangeable.
     */
    private fun paymentBody(
        packageName: String, country: String,
        emailCompany: String, emailClient: String,
        document: Map<String, Any?>
    ): Map<String, Any?> = mapOf(
        "package" to packageName,
        "plan" to packageName.lowercase(Locale.ROOT),
        "tier" to packageName.lowercase(Locale.ROOT),
        "documentCount" to if (packageName.equals("completo", true)) 3 else 1,
        "country" to country,
        "countryCode" to countryCode(country),
        "emailCompany" to emailCompany,
        "companyEmail" to emailCompany,
        "emailClient" to emailClient,
        "clientEmail" to emailClient,
        "documentNumber" to document["docNumber"],
        "trade" to document["trade"],
        "document" to document
    ) + document


    /** ISO code for the Presupuesto countries (iOS contract countryCode). */
    private fun countryCode(country: String): String = when (country.trim().lowercase(Locale.ROOT)) {
        "argentina" -> "AR"
        "brasil", "brazil" -> "BR"
        "bolivia" -> "BO"
        "chile" -> "CL"
        "colombia" -> "CO"
        "perú", "peru" -> "PE"
        "ecuador" -> "EC"
        "paraguay" -> "PY"
        "uruguay" -> "UY"
        "venezuela" -> "VE"
        "guyana" -> "GY"
        "suriname" -> "SR"
        else -> ""
    }

    /** Best-effort cancel of an unpaid intent when PaymentSheet is abandoned. */
    suspend fun cancelPayment(context: Context, paymentIntentId: String) {
        withContext(Dispatchers.IO) {
            try {
                post(context, "Presupuesto/CancelPayment",
                    mapOf("paymentIntentId" to paymentIntentId))
            } catch (_: Exception) {
                // Abandoned intents expire on Stripe's side; never block the UI.
            }
        }
    }

    private fun priceInfo(json: JsonObject?): PriceInfo? {
        if (json == null) return null
        return PriceInfo(
            amountMinor = json.long("amountMinor") ?: json.long("amount"),
            currency = json.str("currency"),
            productId = json.str("productId"),
            priceId = json.str("priceId"),
            displayAmount = json.str("displayAmount") ?: json.str("display")
        )
    }

    private fun post(context: Context, path: String, body: Map<String, Any?>): JsonObject {
        val base = BuildConfig.BASE_URL.trimEnd('/') + "/"
        val builder = Request.Builder()
            .url(base + path)
            .post(gson.toJson(body).toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .header("Api-Key", APP_API_KEY)
        loginToken(context)?.let { builder.header("Authorization", "Bearer $it") }
        httpClient.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = try {
                if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject
            } catch (_: Exception) {
                JsonObject()
            }
            if (!response.isSuccessful) {
                val serverMessage = json.str("message") ?: json.str("error")
                throw HttpException(
                    response.code,
                    serverMessage?.takeIf { it.isNotBlank() }
                        ?: "No se pudo completar el pago (HTTP ${response.code}). Inténtalo de nuevo."
                )
            }
            // Tolerate a {data:{...}} envelope like other backend responses.
            return json.obj("data") ?: json
        }
    }

    /** Login token, stored by TokenDataSource (same prefs ReceptionistApi reads). */
    private fun loginToken(context: Context): String? {
        val raw = context.applicationContext
            .getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE)
            .getString("token", null) ?: return null
        var token = raw.trim().trim('"').trim()
        while (token.startsWith("Bearer ", ignoreCase = true)) {
            token = token.substring(7).trim().trim('"').trim()
        }
        return token.takeIf { it.isNotBlank() }
    }

    // Case-insensitive field access (camelCase / PascalCase serializers).
    private fun JsonObject.entry(name: String) =
        entrySet().firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            ?.takeUnless { it.isJsonNull }

    private fun JsonObject.str(name: String): String? =
        entry(name)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private fun JsonObject.long(name: String): Long? =
        entry(name)?.takeIf { it.isJsonPrimitive }?.let {
            try { it.asLong } catch (_: Exception) { null }
        }

    private fun JsonObject.bool(name: String): Boolean =
        entry(name)?.takeIf { it.isJsonPrimitive }?.let {
            try { it.asBoolean } catch (_: Exception) { false }
        } ?: false

    private fun JsonObject.double(name: String): Double? =
        entry(name)?.takeIf { it.isJsonPrimitive }?.let { try { it.asDouble } catch (_: Exception) { null } }


    data class QuoteItem(
        val id: String, val fileName: String, val customerName: String,
        val serviceName: String, val amount: Double, val currency: String,
        val createdUtc: String, val status: String
    )


    suspend fun archiveQuote(
        context: Context, paymentIntentId: String, document: Map<String, Any?>,
        amount: Double, currency: String, packageName: String
    ): QuoteItem = withContext(Dispatchers.IO) {
        val body = mapOf(
            "paymentIntentId" to paymentIntentId,
            "documentNumber" to (document["docNumber"] ?: ""),
            "customerName" to (document["client"] ?: ""),
            "customerEmail" to (document["emailClient"] ?: ""),
            "serviceName" to (document["trade"] ?: ""),
            "address" to (document["address"] ?: ""),
            "providerName" to (document["company"] ?: ""),
            "description" to (document["services"]?.toString() ?: ""),
            "amount" to amount, "currency" to currency,
            "date" to (document["date"] ?: ""),
            "installationDate" to (document["installDate"] ?: ""),
            "country" to (document["country"] ?: ""),
            "countryCode" to (document["countryCode"] ?: ""),
            "countryLaw" to (document["countryLaw"] ?: ""),
            "countryDescription" to (document["countryDescription"] ?: ""),
            "taxId" to (document["taxId"] ?: ""),
            "providerPhone" to (document["whatsapp"] ?: ""),
            "providerEmail" to (document["emailCompany"] ?: ""),
            "paymentMethod" to (document["paymentMethod"] ?: ""),
            "packageName" to packageName,
            "labor" to (document["labor"] ?: 0),
            "materials" to (document["materials"] ?: 0),
            "discount" to (document["discount"] ?: 0),
            "services" to (document["services"] ?: emptyList<Any>())
        )
        val json = post(context, "Presupuesto/Archive", body)
        QuoteItem(json.str("id") ?: throw IOException("El servidor no devolvió el documento."),
            json.str("fileName") ?: "Presupuesto.pdf", json.str("customerName") ?: "",
            json.str("serviceName") ?: "", json.double("amount") ?: amount,
            json.str("currency") ?: currency, json.str("createdUtc") ?: "", json.str("status") ?: "created")
    }

    suspend fun allQuotes(context: Context, search: String = "", sort: String = "newest"): List<QuoteItem> =
        withContext(Dispatchers.IO) {
            val base = BuildConfig.BASE_URL.trimEnd('/') + "/"
            val url = base + "Presupuesto/AllQuotes?search=" +
                java.net.URLEncoder.encode(search, "UTF-8") + "&sort=" + sort
            val request = Request.Builder().url(url).get().header("Accept", "application/json").header("Api-Key", APP_API_KEY)
                .apply { loginToken(context)?.let { header("Authorization", "Bearer $it") } }.build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw HttpException(response.code, "No se pudieron cargar las ofertas.")
                val array = JsonParser.parseString(body).asJsonArray
                array.mapNotNull { el ->
                    val o = el.asJsonObject
                    val id = o.str("id") ?: return@mapNotNull null
                    QuoteItem(id, o.str("fileName") ?: "Presupuesto.pdf",
                        o.str("customerName") ?: "", o.str("serviceName") ?: "",
                        o.double("amount") ?: 0.0, o.str("currency") ?: "",
                        o.str("createdUtc") ?: "", o.str("status") ?: "")
                }
            }
        }

    suspend fun downloadQuote(context: Context, id: String): Pair<ByteArray, String> =
        withContext(Dispatchers.IO) {
            val base = BuildConfig.BASE_URL.trimEnd('/') + "/"
            val request = Request.Builder().url(base + "Presupuesto/Download/" + id).get().header("Api-Key", APP_API_KEY)
                .apply { loginToken(context)?.let { header("Authorization", "Bearer $it") } }.build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw HttpException(response.code, "No se pudo descargar el PDF.")
                val fileName = response.header("Content-Disposition")?.substringAfter("filename=")?.trim('"')
                    ?: "Presupuesto.pdf"
                Pair(response.body?.bytes() ?: ByteArray(0), fileName)
            }
        }

    private fun JsonObject.obj(name: String): JsonObject? =
        entry(name)?.takeIf { it.isJsonObject }?.asJsonObject
}

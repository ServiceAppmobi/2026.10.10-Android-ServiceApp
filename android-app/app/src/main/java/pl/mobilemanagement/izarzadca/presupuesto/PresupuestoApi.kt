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
 * Android client for the Presupuesto package and cloud archive endpoints,
 * aligned with the iOS client. The backend generates the PDF documents only
 * after Stripe confirms a succeeded PaymentIntent and verifies its owner,
 * purpose, amount, currency and paid package entitlement.
 *
 * Package prices are fetched from POST Presupuesto/Prices using the selected
 * document country. CreatePaymentIntent resolves the same server-side price;
 * the app never calculates or submits an authoritative amount.
 *
 * Contract (base = BuildConfig.CORE_API_BASE_URL, i.e. ".../api/"):
 *  POST Presupuesto/Prices -> {inicio, completo, countryCode}
 *  POST Presupuesto/CreatePaymentIntent -> {paymentIntentId, clientSecret,
 *    customerId, ephemeralKeySecret, publishableKey, amountMinor, currency}
 *  POST Presupuesto/ConfirmPayment -> {paid, status, paymentIntentId,
 *    transactionId, plan, documentCount, countryCode}
 *  POST Presupuesto/Archive -> {id, fileName, documents}
 *  GET Presupuesto/AllQuotes -> {documents}
 *  GET Presupuesto/Download/{id}?documentType=... -> application/pdf
 *
 * The authenticated provider Bearer token is sent with the app API key.
 */
object PresupuestoApi {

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

    data class ArchiveDocument(val type: String, val fileName: String)

    data class ArchiveItem(
        val id: String,
        val fileName: String,
        val customerName: String,
        val serviceName: String,
        val amount: Double,
        val currency: String,
        val documents: List<ArchiveDocument> = emptyList()
    )

    class HttpException(val code: Int, message: String) : IOException(message)

    private val gson = Gson()
    private const val APP_API_KEY = "058b1cda-9f08-400b-9da7-dda747e91cd0"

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

    /** Fetches server-calculated package prices for the selected document country. */
    suspend fun fetchPrices(context: Context, country: String): Prices =
        withContext(Dispatchers.IO) {
            val json = post(context, "Presupuesto/Prices",
                mapOf("country" to country, "countryCode" to countryCode(country)))
            Prices(
                inicio = priceInfo(json.obj("inicio")),
                completo = priceInfo(json.obj("completo"))
            )
        }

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
        "canadá", "canada" -> "CA"
        "estados unidos", "united states", "united states of america" -> "US"
        "méxico", "mexico" -> "MX"
        "belice", "belize" -> "BZ"
        "costa rica" -> "CR"
        "el salvador" -> "SV"
        "guatemala" -> "GT"
        "honduras" -> "HN"
        "nicaragua" -> "NI"
        "panamá", "panama" -> "PA"
        "antigua y barbuda", "antigua and barbuda" -> "AG"
        "bahamas" -> "BS"
        "barbados" -> "BB"
        "cuba" -> "CU"
        "dominica" -> "DM"
        "república dominicana", "republica dominicana", "dominican republic" -> "DO"
        "granada", "grenada" -> "GD"
        "haití", "haiti" -> "HT"
        "jamaica" -> "JM"
        "san cristóbal y nieves", "san cristobal y nieves", "saint kitts and nevis" -> "KN"
        "santa lucía", "santa lucia", "saint lucia" -> "LC"
        "san vicente y las granadinas", "saint vincent and the grenadines" -> "VC"
        "trinidad y tobago", "trinidad and tobago" -> "TT"
        else -> ""
    }

    /** Archives the paid quote in the authenticated provider's SharePoint folder. */
    suspend fun archive(
        context: Context,
        paymentIntentId: String,
        packageName: String,
        document: Map<String, Any?>,
        paidCurrency: String? = null
    ): ArchiveItem = withContext(Dispatchers.IO) {
        val country = document["country"]?.toString().orEmpty()
        val code = countryCode(country)
        // The archive endpoint validates the document currency against the
        // server-created PaymentIntent, so use the actual paid price currency.
        val archiveCurrency = paidCurrency?.takeIf { it.isNotBlank() } ?: currencyForCountry(code)
        val json = post(context, "Presupuesto/Archive", mapOf(
            "paymentIntentId" to paymentIntentId,
            "documentNumber" to document["docNumber"],
            "customerName" to document["client"],
            "customerEmail" to document["emailClient"],
            "serviceName" to document["trade"],
            "address" to document["address"],
            "providerName" to document["company"],
            "description" to "",
            "amount" to ((document["total"] as? Number)?.toDouble() ?: 0.0),
            "currency" to archiveCurrency,
            "date" to document["date"],
            "country" to country,
            "countryCode" to code,
            "countryLaw" to document["countryLaw"],
            "countryDescription" to document["countryDescription"],
            "taxId" to document["taxId"],
            "providerPhone" to document["whatsapp"],
            "providerEmail" to document["emailCompany"],
            "installationDate" to document["installDate"],
            "paymentMethod" to document["paymentMethod"],
            "packageName" to packageName.uppercase(Locale.ROOT),
            "labor" to document["labor"],
            "materials" to document["materials"],
            "discount" to document["discount"],
            "services" to document["services"]
        ))
        ArchiveItem(
            id = json.str("id") ?: throw IOException("El servidor no devolvió el identificador del archivo."),
            fileName = json.str("fileName") ?: "Presupuesto.pdf",
            customerName = json.str("customerName") ?: "",
            serviceName = json.str("serviceName") ?: "",
            amount = json.double("amount") ?: 0.0,
            currency = json.str("currency") ?: archiveCurrency,
            documents = archiveDocuments(json)
        )
    }

    suspend fun allQuotes(context: Context): List<ArchiveItem> = withContext(Dispatchers.IO) {
        val json = getJson(context, "Presupuesto/AllQuotes")
        val array = json.array("documents") ?: return@withContext emptyList()
        array.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val item = element.asJsonObject
            ArchiveItem(
                id = item.str("id") ?: return@mapNotNull null,
                fileName = item.str("fileName") ?: "Presupuesto.pdf",
                customerName = item.str("customerName") ?: "",
                serviceName = item.str("serviceName") ?: "",
                amount = item.double("amount") ?: 0.0,
                currency = item.str("currency") ?: "",
                documents = archiveDocuments(item)
            )
        }
    }

    suspend fun downloadQuote(context: Context, id: String, documentType: String = "presupuesto"): java.io.File =
        withContext(Dispatchers.IO) {
            val url = BuildConfig.CORE_API_BASE_URL.trimEnd('/') + "/Presupuesto/Download/" + id +
                "?documentType=" + java.net.URLEncoder.encode(documentType, "UTF-8")
            val builder = Request.Builder().url(url).get()
                .header("Accept", "application/pdf")
                .header("Api-Key", APP_API_KEY)
            loginToken(context)?.let { builder.header("Authorization", "Bearer $it") }
            httpClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) throw HttpException(response.code, "No se pudo descargar el documento.")
                val file = java.io.File(context.cacheDir, "Presupuesto-$id-$documentType.pdf")
                response.body?.byteStream()?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IOException("El servidor devolvió un documento vacío.")
                file
            }
        }

    // Each COMPLETO entitlement is represented by three separately downloadable PDFs.
    private fun archiveDocuments(json: JsonObject): List<ArchiveDocument> =
        json.array("documents")?.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val item = element.asJsonObject
            ArchiveDocument(
                type = item.str("type") ?: "presupuesto",
                fileName = item.str("fileName") ?: "Presupuesto.pdf"
            )
        } ?: emptyList()

    private fun currencyForCountry(code: String): String = when (code) {
        "BR" -> "BRL"
        "CL" -> "CLP"
        "CO" -> "COP"
        "PE" -> "PEN"
        "UY" -> "UYU"
        else -> "USD"
    }

    private fun getJson(context: Context, path: String): JsonObject {
        val base = BuildConfig.CORE_API_BASE_URL.trimEnd('/') + "/"
        val builder = Request.Builder().url(base + path).get()
            .header("Accept", "application/json")
            .header("Api-Key", APP_API_KEY)
        loginToken(context)?.let { builder.header("Authorization", "Bearer $it") }
        httpClient.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = try { if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject }
                catch (_: Exception) { JsonObject() }
            if (!response.isSuccessful) throw HttpException(response.code,
                json.str("message") ?: "No se pudo cargar el archivo de presupuestos.")
            return json.obj("data") ?: json
        }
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

    private fun JsonObject.array(name: String) =
        entry(name)?.takeIf { it.isJsonArray }?.asJsonArray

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
        val base = BuildConfig.CORE_API_BASE_URL.trimEnd('/') + "/"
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

    private fun JsonObject.double(name: String): Double? =
        entry(name)?.takeIf { it.isJsonPrimitive }?.let {
            try { it.asDouble } catch (_: Exception) { null }
        }

    private fun JsonObject.bool(name: String): Boolean =
        entry(name)?.takeIf { it.isJsonPrimitive }?.let {
            try { it.asBoolean } catch (_: Exception) { false }
        } ?: false

    private fun JsonObject.obj(name: String): JsonObject? =
        entry(name)?.takeIf { it.isJsonObject }?.asJsonObject
}

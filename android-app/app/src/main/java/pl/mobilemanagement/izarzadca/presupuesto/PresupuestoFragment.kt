package pl.mobilemanagement.izarzadca.presupuesto

import pl.mobilemanagement.izarzadca.R

import android.content.Intent
import android.content.ClipData
import android.app.AlertDialog
import android.graphics.Color
import android.net.Uri
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Patterns
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.core.content.FileProvider
import com.stripe.android.PaymentConfiguration
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import timber.log.Timber
import java.text.NumberFormat
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Presupuesto + Garantía + Manual de Uso wizard — Android parity with iOS
 * PresupuestoViewController (data → package → payment → send).
 *
 * Payment is real Stripe: the backend creates a PaymentIntent for the
 * existing Stripe price of the chosen package/country, this screen presents
 * Stripe PaymentSheet, and only after backend confirmation does the app
 * generate and archive the PDF locally. Cloud archive sync is not claimed
 * until the existing WebService exposes the archive endpoints.
 */
class PresupuestoFragment : Fragment() {

    private data class Country(val name: String, val law: String, val desc: String)
    private data class Service(val name: String, val price: Double)

    private enum class Package(val key: String, val title: String) {
        INICIO("inicio", "INICIO"), COMPLETO("completo", "COMPLETO")
    }

    // Form state (same sample defaults as iOS / the design prototype).
    private var step = 1
    private var countryIndex = 2 // Bolivia, as in the prototype
    private var trade = "Electricista"
    private var company = "Test"
    private var taxId = "30-12883837"
    private var whatsapp = "+353877889225"
    private var emailCompany = "karolak.pawel@gmail.com"
    private var client = "Mariana Lopez"
    private var emailClient = "pawel.karolak@serviceapp.mobi"
    private var docNumber = "123"
    private var address = "Calle Sol 12, Marbella"
    private var date = "15/06/2026"
    private var installDate = "20/06/2026"
    private var labor = "89000"
    private var materials = "54000"
    private var discount = "2"
    private var paymentMethod = "Tarjeta"
    private val selected = mutableListOf<Service>()
    private var chosenPackage: Package? = null
    private var sentChannels = mutableListOf<String>()
    private var transaction = ""
    private var archivedQuote: PresupuestoApi.ArchiveItem? = null
    private var archiveError: String? = null
    private var isArchiving = false

    // Payment state.
    private var prices: PresupuestoApi.Prices? = null
    private var pricesCountry: String? = null
    private var pricesLoading = false
    private var isPaying = false
    private var pendingPaymentIntentId: String? = null // sheet completed, confirm pending/failed
    private var createdPaymentIntentId: String? = null // intent behind the open sheet
    private var paidPrice: PresupuestoApi.PriceInfo? = null
    private var currentPdfFile: File? = null
    private var preparedPaymentIntent: PresupuestoApi.PaymentIntentData? = null
    private var preparedForPackage: Package? = null
    private var preparedEmailCompany = ""
    private var preparedEmailClient = ""
    private var preparingPrice = false

    private lateinit var paymentSheet: PaymentSheet
    private lateinit var scroll: ScrollView
    private lateinit var container: LinearLayout
    private var scope: CoroutineScope? = null
    private val totalLabels = mutableListOf<TextView>()
    private val breakdownLabels = mutableListOf<TextView>()

    private val country: Country get() = COUNTRIES[countryIndex]
    private val servicesSum: Double get() = selected.sumOf { it.price }
    private val total: Double
        get() = max(0.0, number(labor) + number(materials) + servicesSum - number(discount))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paymentSheet = PaymentSheet(this, ::onPaymentSheetResult)
    }

    override fun onCreateView(
        inflater: LayoutInflater, parent: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scroll = ScrollView(requireContext()).apply { setBackgroundColor(BG) }
        container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        scroll.addView(container)
        rebuild()
        return scroll
    }

    override fun onDestroyView() {
        scope?.cancel()
        scope = null
        super.onDestroyView()
    }

    // MARK: - Rendering helpers

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun label(
        text: String, size: Float = 14f, bold: Boolean = false,
        color: Int = INK, gravity: Int = Gravity.START
    ): TextView = TextView(requireContext()).apply {
        this.text = PresupuestoStrings.tr(text)
        textSize = size
        setTextColor(color)
        this.gravity = gravity
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun card(): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Color.WHITE, 20)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun box(color: Int): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(color, 16)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6); bottomMargin = dp(6) }
    }

    private fun primaryButton(text: String, enabled: Boolean = true, onTap: () -> Unit): Button =
        Button(requireContext()).apply {
            this.text = PresupuestoStrings.tr(text)
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(if (enabled) DEEP_BLUE else MUTED, 14)
            isEnabled = enabled
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)
            ).apply { topMargin = dp(6) }
            setOnClickListener { onTap() }
        }

    private fun outlineButton(text: String, enabled: Boolean = true, onTap: () -> Unit): Button =
        Button(requireContext()).apply {
            this.text = PresupuestoStrings.tr(text)
            isAllCaps = false
            textSize = 15f
            setTextColor(DEEP_BLUE)
            background = rounded(Color.WHITE, 14, LINE)
            isEnabled = enabled
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)
            ).apply { topMargin = dp(6) }
            setOnClickListener { onTap() }
        }

    private fun chip(text: String, isSelected: Boolean, onTap: () -> Unit): Button =
        Button(requireContext()).apply {
            this.text = PresupuestoStrings.tr(text)
            isAllCaps = false
            textSize = 12f
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(if (isSelected) Color.WHITE else INK)
            background = rounded(if (isSelected) DEEP_BLUE else SOFT, 20, if (isSelected) null else LINE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6); bottomMargin = dp(6) }
            setOnClickListener { onTap() }
        }

    /** Simple wrapping row of chips (rows of buttons, like the iOS flow view). */
    private fun chipFlow(items: List<Button>): LinearLayout {
        val root = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        var row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(row)
        var rowWidth = 0
        val maxWidth = resources.displayMetrics.widthPixels - dp(64)
        for (item in items) {
            item.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val w = item.measuredWidth + dp(6)
            if (rowWidth + w > maxWidth && row.childCount > 0) {
                row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                root.addView(row)
                rowWidth = 0
            }
            row.addView(item)
            rowWidth += w
        }
        return root
    }

    private fun field(
        caption: String, value: String, inputType: Int = InputType.TYPE_CLASS_TEXT,
        onChange: (String) -> Unit
    ): LinearLayout {
        val wrap = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        wrap.addView(label(caption, 12f, bold = true, color = MUTED))
        val edit = EditText(requireContext()).apply {
            setText(value)
            hint = PresupuestoStrings.tr(caption)
            this.inputType = inputType
            textSize = 14f
            setTextColor(INK)
            background = rounded(SOFT, 12, LINE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString().orEmpty()) }
            })
        }
        wrap.addView(edit)
        return wrap
    }

    private fun toast(text: String) =
        Toast.makeText(requireContext(), PresupuestoStrings.tr(text), Toast.LENGTH_LONG).show()

    private fun go(to: Int) {
        if (to == 1 && pendingPaymentIntentId == null) {
            val oldId = preparedPaymentIntent?.paymentIntentId ?: createdPaymentIntentId
            preparedPaymentIntent = null
            preparedForPackage = null
            createdPaymentIntentId = null
            oldId?.let { id -> scope?.launch { PresupuestoApi.cancelPayment(requireContext(), id) } }
        }
        step = to
        rebuild()
        scroll.scrollTo(0, 0)
        if (to == 3 && pendingPaymentIntentId == null) preparePaymentIntentForDisplay()
    }

    private fun rebuild() {
        if (!::container.isInitialized) return
        totalLabels.clear()
        breakdownLabels.clear()
        container.removeAllViews()
        container.addView(headerCard())
        when (step) {
            1 -> dataStep()
            2 -> packageStep()
            3 -> paymentStep()
            else -> sendStep()
        }
    }

    private fun headerCard(): View {
        val header = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(DEEP_BLUE, BLUE)
            ).apply { cornerRadius = dp(24).toFloat() }
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        header.addView(label("Presupuesto + Garantía + Manual de Uso.", 18f, true, Color.WHITE))
        header.addView(label(
            "Genera documentos profesionales para Sudamérica en minutos.", 12f,
            color = Color.argb(230, 255, 255, 255)
        ))
        header.addView(label(
            "Presupuesto · Nuevo documento · Paso $step / 4", 11f, true,
            Color.argb(217, 255, 255, 255)
        ).apply { setPadding(0, dp(6), 0, dp(10)) })
        val steps = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("1 Datos", "2 Paquete", "3 Pago", "4 Enviar").forEachIndexed { index, text ->
            val n = index + 1
            val reached = step >= n
            val cell = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            cell.addView(label(
                if (step > n) "✓" else "$n", 12f, true,
                if (reached) BLUE else Color.WHITE, Gravity.CENTER
            ).apply {
                background = rounded(
                    if (reached) Color.WHITE else Color.argb(64, 255, 255, 255), 13
                )
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                gravity = Gravity.CENTER
            })
            cell.addView(label(text, 10f, true, Color.WHITE, Gravity.CENTER))
            steps.addView(cell)
        }
        header.addView(steps)
        return header
    }

    private fun totalLabel(size: Float, color: Int): TextView =
        label(PresupuestoStrings.tr("TOTAL $ ${money(total)}"), size, true, color).also { totalLabels.add(it) }

    private fun refreshTotals() {
        totalLabels.forEach { it.text = PresupuestoStrings.tr("TOTAL $ ${money(total)}") }
        val values = listOf(number(labor), number(materials), servicesSum, -number(discount))
        breakdownLabels.zip(values).forEach { (view, value) ->
            view.text = (if (value < 0) "−$" else "$") + money(abs(value))
        }
    }

    // MARK: - Step 1: data

    private fun dataStep() {
        container.addView(outlineButton("Todos los presupuestos guardados") { showLocalArchive() })
        val countryCard = card()
        countryCard.addView(label("1 · Completa los datos", 16f, true))
        countryCard.addView(label("País", 12f, true, MUTED))
        countryCard.addView(chipFlow(COUNTRIES.mapIndexed { index, item ->
            chip(item.name, index == countryIndex) {
                countryIndex = index
                prices = null
                pricesCountry = null
                rebuild()
            }
        }))
        countryCard.addView(box(BLUE_SOFT).apply {
            addView(label(country.law, 12f, true, DEEP_BLUE))
            addView(label(country.desc, 12f))
        })
        countryCard.addView(label("2 · Busca tu oficio", 16f, true))
        val tradeListHolder = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
        }
        fun renderTrades(query: String) {
            tradeListHolder.removeAllViews()
            val filtered = TRADES.filter {
                query.isBlank() || it.lowercase().contains(query.trim().lowercase())
            }
            tradeListHolder.addView(chipFlow(filtered.map { name ->
                chip(if (name == trade) "$name ✓" else name, name == trade) {
                    trade = name
                    selected.clear()
                    rebuild()
                }
            }))
            tradeListHolder.addView(label("Oficio seleccionado: $trade", 12f, color = MUTED))
        }
        countryCard.addView(field("Ej: electricista, piscina...", "") { renderTrades(it) })
        countryCard.addView(tradeListHolder)
        renderTrades("")
        container.addView(countryCard)

        val formCard = card()
        formCard.addView(label("3 · Datos del documento", 16f, true))
        formCard.addView(outlineButton("Ejemplo completado") {
            company = "Test"; taxId = "30-12883837"; whatsapp = "+353877889225"
            emailCompany = "karolak.pawel@gmail.com"; client = "Mariana Lopez"
            emailClient = "pawel.karolak@serviceapp.mobi"; docNumber = "123"
            address = "Calle Sol 12, Marbella"; date = "15/06/2026"
            installDate = "20/06/2026"; labor = "89000"; materials = "54000"
            discount = "2"; paymentMethod = "Tarjeta"; selected.clear()
            rebuild(); toast("Ejemplo completado")
        })
        formCard.addView(field("Nombre empresa", company) { company = it })
        formCard.addView(field("CUIT/RUT", taxId) { taxId = it })
        formCard.addView(field("WhatsApp", whatsapp, InputType.TYPE_CLASS_PHONE) { whatsapp = it })
        formCard.addView(field(
            "E-mail empresa/prestador", emailCompany,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        ) { emailCompany = it })
        formCard.addView(field("Nombre cliente", client) { client = it })
        formCard.addView(field(
            "E-mail cliente", emailClient,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        ) { emailClient = it })
        formCard.addView(field("N° documento", docNumber) { docNumber = it })
        formCard.addView(field("Dirección instalación", address) { address = it })
        formCard.addView(field("Fecha", date) { date = it })
        formCard.addView(field("Fecha instalación", installDate) { installDate = it })
        val decimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        formCard.addView(field("Precio mano de obra", labor, decimal) { labor = it; refreshTotals() })
        formCard.addView(field("Materiales", materials, decimal) { materials = it; refreshTotals() })
        formCard.addView(field("Descuento", discount, decimal) { discount = it; refreshTotals() })
        formCard.addView(label("Forma de pago", 12f, true, MUTED))
        formCard.addView(chipFlow(listOf("Tarjeta", "Efectivo", "Transferencia").map { method ->
            chip(method, method == paymentMethod) { paymentMethod = method; rebuild() }
        }))
        formCard.addView(box(SOFT).apply {
            addView(label("Total en vivo", 11f, true, MUTED))
            for (caption in listOf("Mano de obra", "Materiales", "Servicios agregados", "Descuento")) {
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                row.addView(label(caption, 12f, color = MUTED).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val value = label("", 12f, true, gravity = Gravity.END)
                breakdownLabels.add(value)
                row.addView(value)
                addView(row)
            }
            addView(totalLabel(18f, DEEP_BLUE))
        })
        container.addView(formCard)

        val preview = card()
        preview.addView(label("Vista previa en vivo", 11f, true, MUTED))
        preview.addView(label(
            "PRESUPUESTO — ${company.ifBlank { "Test" }}", 15f, true
        ))
        preview.addView(label(
            "Cliente ${client.ifBlank { "Mariana Lopez" }} · $trade · ${country.name}",
            12f, color = MUTED
        ))
        preview.addView(label(country.law, 11f, color = MUTED))
        preview.addView(label("Servicios sugeridos — toca para agregar:", 12f, true))
        for (service in SERVICES[trade].orEmpty()) {
            val added = selected.contains(service)
            preview.addView(Button(requireContext()).apply {
                text = "${if (added) "✓" else "+"} ${service.name}    $${money(service.price)}"
                isAllCaps = false
                textSize = 12f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(if (added) EMERALD else INK)
                background = rounded(if (added) GREEN_SOFT else SOFT, 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener {
                    if (added) selected.remove(service) else selected.add(service)
                    rebuild()
                }
            })
        }
        if (selected.isNotEmpty()) {
            preview.addView(label(
                "Agregados: ${selected.joinToString(", ") { it.name }}", 11f, color = MUTED
            ))
        }
        preview.addView(totalLabel(16f, INK))
        container.addView(preview)

        container.addView(primaryButton("Continuar al pago →") {
            if (company.isBlank() || client.isBlank()) {
                toast("Ingresa el nombre de la empresa y del cliente")
            } else {
                go(2)
            }
        })
        refreshTotals()
    }

    // MARK: - Step 2: package (prices from the backend/Stripe catalogue)

    private fun priceFor(pkg: Package): PresupuestoApi.PriceInfo? = when (pkg) {
        Package.INICIO -> prices?.inicio
        Package.COMPLETO -> prices?.completo
    }

    private fun loadPrices() {
        if (pricesLoading || pricesCountry == country.name) return
        pricesLoading = true
        val requestedCountry = country.name
        scope?.launch {
            try {
                prices = PresupuestoApi.fetchPrices(requireContext(), requestedCountry)
                pricesCountry = requestedCountry
            } catch (e: Exception) {
                Timber.w(e, "Presupuesto prices unavailable")
                prices = null
                pricesCountry = requestedCountry // do not loop; amount shows at payment
            } finally {
                pricesLoading = false
                if (step == 2) rebuild()
            }
        }
    }

    private fun packageStep() {
        container.addView(label("Elige tu paquete", 18f, true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        fun packageCard(pkg: Package, subtitle: String, bullets: List<String>): View {
            val isSelected = chosenPackage == pkg
            val view = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(
                    if (isSelected) BLUE_SOFT else Color.WHITE, 22,
                    if (isSelected) DEEP_BLUE else LINE
                )
                setPadding(dp(16), dp(16), dp(16), dp(16))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
                isClickable = true
                isFocusable = true
                setOnClickListener { chosenPackage = pkg; rebuild() }
            }
            view.addView(label(PresupuestoStrings.tr(pkg.title) + if (isSelected) "  ✓" else "", 13f, true,
                if (isSelected) DEEP_BLUE else MUTED))
            val priceText = priceFor(pkg)?.display()
                ?: if (pricesLoading) "…" else "Precio final en Stripe"
            view.addView(label(priceText, 22f, true))
            view.addView(label(subtitle, 12f, true))
            bullets.forEach { view.addView(label("• $it", 12f, color = MUTED)) }
            return view
        }
        container.addView(packageCard(
            Package.INICIO, "1 documento",
            listOf("1 presupuesto + garantía + manual", "Los 18 oficios")
        ))
        container.addView(packageCard(
            Package.COMPLETO, "Paquete Completo, 3 documentos",
            listOf(
                "Paquete Completo, 3 documentos", "Los 18 oficios",
                "Ejemplos completados", "Guardar documentos",
                "35 países de América"
            )
        ))
        container.addView(label(getString(R.string.quotes_tax_exclusive), 11f, color = MUTED))
        container.addView(outlineButton("Atrás") { go(1) })
        container.addView(primaryButton("Continuar", enabled = chosenPackage != null) {
            if (chosenPackage != null) go(3)
        })
    }

    // MARK: - Step 3: real Stripe payment (PaymentSheet, no raw card fields)

    private fun paymentStep() {
        val pkg = chosenPackage ?: Package.INICIO
        val amount = preparedPaymentIntent?.takeIf { preparedForPackage == pkg }?.price?.display()
            ?: priceFor(pkg)?.display()
        val priceText = amount ?: if (preparingPrice) "Calculating price..." else "Price will be calculated before payment"
        val summary = "Resumen: ${pkg.title} — " +
            (if (pkg == Package.COMPLETO) "3 documentos" else "1 documento") +
            " · $priceText"
        val payCard = card()
        payCard.addView(label("4 - Pagar para generar y enviar por e-mail", 16f, true))
        payCard.addView(label(
            "Al confirmar el pago, el sistema libera el documento completo y lo envía automáticamente.",
            12f, color = MUTED
        ))
        payCard.addView(box(BLUE_SOFT).apply {
            addView(label("💳  $summary", 12f, true))
        })
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        payCard.addView(field("E-mail empresa", emailCompany, emailType) { emailCompany = it })
        payCard.addView(field("E-mail cliente", emailClient, emailType) { emailClient = it })
        payCard.addView(label(
            "🔒 Pago seguro con Stripe. Los datos de tu tarjeta los procesa Stripe; " +
                "la app nunca los ve ni los guarda.",
            11f, color = MUTED
        ))
        container.addView(payCard)

        container.addView(outlineButton("Atrás", enabled = !isPaying && pendingPaymentIntentId == null) { go(2) })
        val preparedMatches = preparedPaymentIntent != null &&
            preparedForPackage == pkg &&
            preparedEmailCompany == emailCompany.trim() &&
            preparedEmailClient == emailClient.trim()
        val payText = when {
            isPaying -> "Procesando pago..."
            pendingPaymentIntentId != null -> "Confirmar pago y enviar documento"
            preparingPrice -> "Calculating price..."
            preparedMatches && amount != null -> "Pagar $amount"
            else -> "Update price"
        }
        container.addView(primaryButton(payText, enabled = !isPaying && !preparingPrice) { pay() })
    }

    private fun documentPayload(): Map<String, Any?> = mapOf(
        "company" to company, "taxId" to taxId, "whatsapp" to whatsapp,
        "emailCompany" to emailCompany, "client" to client,
        "emailClient" to emailClient, "docNumber" to docNumber,
        "address" to address, "date" to date, "installDate" to installDate,
        "labor" to number(labor), "materials" to number(materials),
        "discount" to number(discount), "paymentMethod" to paymentMethod,
        "country" to country.name, "countryLaw" to country.law,
        "countryDescription" to country.desc,
        "trade" to trade,
        "services" to selected.map { mapOf("name" to it.name, "price" to it.price) },
        "total" to total
    )

    /**
     * Create the server-priced PaymentIntent before the customer pays so the
     * exact country/package amount is visible on the payment screen. Creating
     * an intent does not charge the card; abandoned intents are cancelled.
     */
    private fun preparePaymentIntentForDisplay() {
        val pkg = chosenPackage ?: return
        if (pendingPaymentIntentId != null) return
        val companyMail = emailCompany.trim()
        val clientMail = emailClient.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(companyMail).matches() ||
            !Patterns.EMAIL_ADDRESS.matcher(clientMail).matches()) return
        if (preparedPaymentIntent != null && preparedForPackage == pkg &&
            preparedEmailCompany == companyMail && preparedEmailClient == clientMail) return
        if (preparingPrice) return

        val oldId = preparedPaymentIntent?.paymentIntentId ?: createdPaymentIntentId
        preparedPaymentIntent = null
        preparedForPackage = null
        createdPaymentIntentId = null
        preparingPrice = true
        rebuild()
        scope?.launch {
            try {
                if (!oldId.isNullOrBlank()) {
                    PresupuestoApi.cancelPayment(requireContext(), oldId)
                }
                val intent = PresupuestoApi.createPaymentIntent(
                    requireContext(), pkg.key, country.name,
                    companyMail, clientMail, documentPayload()
                )
                val stillCurrent = step == 3 && chosenPackage == pkg &&
                    emailCompany.trim() == companyMail && emailClient.trim() == clientMail
                if (stillCurrent) {
                    preparedPaymentIntent = intent
                    preparedForPackage = pkg
                    preparedEmailCompany = companyMail
                    preparedEmailClient = clientMail
                    paidPrice = intent.price
                    createdPaymentIntentId = intent.paymentIntentId
                } else {
                    intent.paymentIntentId?.let { PresupuestoApi.cancelPayment(requireContext(), it) }
                }
            } catch (e: Exception) {
                Timber.w(e, "Presupuesto price preflight failed")
                toast(e.message ?: "Could not calculate the price. Try again.")
            } finally {
                preparingPrice = false
                if (step == 3) rebuild()
            }
        } ?: run {
            preparingPrice = false
            toast("Could not calculate the price. Try again.")
        }
    }

    private fun pay() {
        val pkg = chosenPackage ?: Package.INICIO
        if (!Patterns.EMAIL_ADDRESS.matcher(emailCompany.trim()).matches()) {
            toast("Ingresa un e-mail de empresa válido"); return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(emailClient.trim()).matches()) {
            toast("Ingresa un e-mail de cliente válido"); return
        }
        // Sheet already completed but backend confirm failed: retry the
        // confirm only — never charge the card a second time.
        pendingPaymentIntentId?.let { confirmWithBackend(it, pkg); return }

        val readyIntent = preparedPaymentIntent
        val matches = readyIntent != null && preparedForPackage == pkg &&
            preparedEmailCompany == emailCompany.trim() &&
            preparedEmailClient == emailClient.trim()
        if (!matches || readyIntent == null) {
            preparePaymentIntentForDisplay()
            toast("The server price is being refreshed. Review it, then tap Pay again.")
            return
        }

        isPaying = true
        paidPrice = readyIntent.price
        createdPaymentIntentId = readyIntent.paymentIntentId
        rebuild()
        try {
            readyIntent.publishableKey?.takeIf { it.isNotBlank() }?.let { key ->
                PaymentConfiguration.init(requireContext(), key)
            }
            val configuration = if (
                !readyIntent.customerId.isNullOrBlank() && !readyIntent.ephemeralKeySecret.isNullOrBlank()
            ) {
                PaymentSheet.Configuration(
                    "ServiceApp",
                    PaymentSheet.CustomerConfiguration(
                        readyIntent.customerId, readyIntent.ephemeralKeySecret
                    )
                )
            } else {
                PaymentSheet.Configuration("ServiceApp")
            }
            paymentSheet.presentWithPaymentIntent(readyIntent.clientSecret, configuration)
        } catch (e: Exception) {
            Timber.w(e, "Presupuesto PaymentSheet presentation failed")
            isPaying = false
            rebuild()
            toast(e.message ?: "Could not open Stripe. Try again.")
        }
    }

    private fun onPaymentSheetResult(result: PaymentSheetResult) {
        val pkg = chosenPackage ?: Package.INICIO
        when (result) {
            is PaymentSheetResult.Canceled -> {
                createdPaymentIntentId?.let { id ->
                    scope?.launch { PresupuestoApi.cancelPayment(requireContext(), id) }
                }
                createdPaymentIntentId = null
                preparedPaymentIntent = null
                preparedForPackage = null
                paidPrice = null
                isPaying = false
                rebuild()
                toast("Pago cancelado. No se hizo ningún cargo.")
            }
            is PaymentSheetResult.Failed -> {
                Timber.w(result.error, "Presupuesto PaymentSheet failed")
                createdPaymentIntentId?.let { id ->
                    scope?.launch { PresupuestoApi.cancelPayment(requireContext(), id) }
                }
                createdPaymentIntentId = null
                preparedPaymentIntent = null
                preparedForPackage = null
                paidPrice = null
                isPaying = false
                rebuild()
                toast("El pago no se completó. Revisa tu tarjeta e inténtalo de nuevo.")
            }
            is PaymentSheetResult.Completed -> {
                // Do not release the document yet: the backend must verify
                // the succeeded PaymentIntent and generate/send it first.
                val intentId = createdPaymentIntentId ?: pendingPaymentIntentId
                if (intentId != null) {
                    pendingPaymentIntentId = intentId
                    confirmWithBackend(intentId, pkg)
                } else {
                    isPaying = false
                    rebuild()
                    toast("Pago recibido, pero falta la referencia. Contacta con soporte.")
                }
            }
        }
    }

    private fun confirmWithBackend(paymentIntentId: String, pkg: Package) {
        isPaying = true
        rebuild()
        scope?.launch {
            try {
                val result = PresupuestoApi.confirmPayment(
                    requireContext(), paymentIntentId, pkg.key, country.name,
                    emailCompany.trim(), emailClient.trim(), documentPayload()
                )
                isPaying = false
                if (result.paid) {
                    pendingPaymentIntentId = null
                    createdPaymentIntentId = null
                    preparedPaymentIntent = null
                    preparedForPackage = null
                    transaction = result.transactionId ?: paymentIntentId
                    isArchiving = true
                    archiveError = null
                    rebuild()
                    try {
                        archivedQuote = PresupuestoApi.archive(
                            requireContext(), paymentIntentId, pkg.key, documentPayload()
                        )
                    } catch (archiveException: Exception) {
                        archiveError = archiveException.message ?: "No se pudo guardar en el archivo en la nube."
                        Timber.w(archiveException, "Presupuesto cloud archive failed")
                    } finally {
                        isArchiving = false
                    }
                    go(4)
                    toast(if (archivedQuote != null) "Pago confirmado y documento archivado" else "Pago confirmado; el archivo en la nube necesita reintento")
                } else {
                    rebuild()
                    toast(result.message ?: "El pago aún no está confirmado. Inténtalo de nuevo.")
                }
            } catch (e: Exception) {
                Timber.w(e, "Presupuesto confirm payment failed")
                isPaying = false
                rebuild()
                toast(
                    e.message
                        ?: "El pago se hizo, pero no pudimos confirmar el envío. " +
                        "Toca «Confirmar pago» para reintentarlo sin volver a pagar."
                )
            }
        }
    }

    // MARK: - Step 4: send (only reachable after backend-confirmed payment)

    private fun message(channel: String, includePdf: Boolean = true): String {
        val clientName = client.ifBlank { "Mariana Lopez" }
        val documentNames = if (chosenPackage == Package.COMPLETO)
            "Presupuesto + Garantía + Manual de Uso" else "Presupuesto"
        return if (channel == "E-mail") {
            "Hola $clientName,\n\nTe envío tu $documentNames.\n\n" +
                "Empresa: $company\nOficio: $trade\nPaís: ${country.name}\n" +
                "N° documento: $docNumber\nDirección: $address\n" +
                "Fecha de instalación: $installDate\nTotal: $${money(total)}\n\n" +
                "${country.law}\n\n" +
                (if (includePdf) "Adjunto: $documentNames (PDF).\n\n"
                 else "El PDF no está disponible en este momento.\n\n") +
                "Gracias,\n$company"
        } else {
            "Hola $clientName, te envío tu $documentNames. " +
                "Total $${money(total)}. Empresa: $company · $trade · ${country.name}. " +
                "N° $docNumber. ${country.law}. ¡Gracias!"
        }
    }

    private fun sendStep() {
        val pkg = chosenPackage ?: Package.INICIO
        val pdfFile = ensurePdf()
        val paid = card()
        paid.addView(label("✓", 28f, true, EMERALD, Gravity.CENTER))
        paid.addView(label("Pago confirmado", 18f, true, gravity = Gravity.CENTER))
        paid.addView(label(
            "Transacción: $transaction", 12f, color = MUTED, gravity = Gravity.CENTER
        ))
        val amount = paidPrice?.display() ?: priceFor(pkg)?.display()
        paid.addView(label(
            "Paquete ${pkg.title}" + (amount?.let { " · $it" } ?: ""),
            12f, true, gravity = Gravity.CENTER
        ))
        paid.addView(label(
            if (pdfFile != null) "PDF generado y guardado en este dispositivo."
            else "El pago está confirmado, pero no se pudo guardar el PDF. Inténtalo de nuevo.",
            12f, color = MUTED, gravity = Gravity.CENTER
        ))
        container.addView(paid)

        val send = card()
        send.addView(label("Enviar documento", 16f, true))
        send.addView(label(
            "Elige un canal para compartir el PDF. La entrega se confirma en la otra aplicación.",
            12f, color = MUTED
        ))
        send.addView(outlineButton("Abrir PDF") { ensurePdf()?.let { openPdf(it) } })
        send.addView(label(
            when {
                isArchiving -> "Guardando en el archivo seguro…"
                archivedQuote != null -> "Guardado en la nube: ${archivedQuote!!.documents.size.coerceAtLeast(1)} documento(s)"
                archiveError != null -> "No se pudo sincronizar: $archiveError"
                else -> "El documento todavía no está sincronizado con la nube."
            }, 12f, color = MUTED
        ))
        if (archivedQuote == null && !isArchiving) {
            send.addView(outlineButton("Reintentar archivo en la nube") { retryCloudArchive() })
        }
        send.addView(outlineButton("Todos los presupuestos guardados") { showLocalArchive() })
        for (channel in listOf("SMS", "WhatsApp", "E-mail")) {
            send.addView(Button(requireContext()).apply {
                text = PresupuestoStrings.tr("Enviar por $channel")
                isAllCaps = false
                textSize = 14f
                setTextColor(DEEP_BLUE)
                background = rounded(BLUE_SOFT, 14)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
                ).apply { topMargin = dp(8) }
                setOnClickListener { share(channel) }
            })
        }
        send.addView(box(SOFT).apply {
            addView(label("Vista previa del documento", 11f, true, MUTED))
            addView(label("PRESUPUESTO — $company", 14f, true))
            addView(label("Cliente $client · $trade · ${country.name}", 12f, color = MUTED))
            addView(label("Total: $ ${money(total)} · ${country.law}", 12f))
        })
        container.addView(send)

        container.addView(outlineButton("Nuevo documento") {
            selected.clear()
            chosenPackage = null
            sentChannels = mutableListOf()
            transaction = ""
            pendingPaymentIntentId = null
            paidPrice = null
            currentPdfFile = null
            archivedQuote = null
            archiveError = null
            isArchiving = false
            go(1)
        })
    }

    private fun ensurePdf(): File? {
        currentPdfFile?.takeIf { it.exists() }?.let { return it }
        return try {
            PresupuestoPdfArchive.create(
                requireContext(), documentPayload(), chosenPackage?.title ?: "INICIO", transaction
            ).also { currentPdfFile = it }
        } catch (e: Exception) {
            Timber.e(e, "Could not generate local Presupuesto PDF")
            toast("No se pudo guardar el PDF. Inténtalo de nuevo.")
            null
        }
    }

    private fun pdfUri(file: File): Uri =
        FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.provider", file)

    private fun openPdf(file: File) {
        try {
            val uri = pdfUri(file)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(view)
        } catch (e: Exception) {
            toast("No hay una aplicación disponible para abrir el PDF.")
        }
    }

    private fun retryCloudArchive() {
        val paymentId = transaction.takeIf { it.startsWith("pi_") } ?: pendingPaymentIntentId.orEmpty()
        val pkg = chosenPackage ?: return
        if (paymentId.isBlank() || isArchiving) {
            toast("No hay una referencia de pago válida para reintentar el archivo.")
            return
        }
        isArchiving = true
        rebuild()
        scope?.launch {
            try {
                archivedQuote = PresupuestoApi.archive(requireContext(), paymentId, pkg.key, documentPayload())
                archiveError = null
                toast("Documento guardado en el archivo de tu cuenta.")
            } catch (e: Exception) {
                val message = e.message ?: "No se pudo guardar en la nube."
                archiveError = message
                toast(message)
            } finally {
                isArchiving = false
                rebuild()
            }
        }
    }

    private fun showLocalArchive() {
        scope?.launch {
            try {
                val remote = PresupuestoApi.allQuotes(requireContext())
                if (remote.isNotEmpty()) {
                    val rows = remote.flatMap { quote ->
                        val docs = quote.documents.ifEmpty {
                            listOf(PresupuestoApi.ArchiveDocument("presupuesto", quote.fileName))
                        }
                        docs.map { document -> quote to document }
                    }
                    AlertDialog.Builder(requireContext())
                        .setTitle("Todos los documentos de tu cuenta")
                        .setItems(rows.map { "${it.second.fileName} · ${it.first.customerName}" }.toTypedArray()) { _, index ->
                            val (quote, document) = rows[index]
                            scope?.launch {
                                try {
                                    val file = PresupuestoApi.downloadQuote(requireContext(), quote.id, document.type)
                                    openPdf(file)
                                } catch (e: Exception) {
                                    toast(e.message ?: "No se pudo descargar el documento.")
                                }
                            }
                        }
                        .setNegativeButton(PresupuestoStrings.tr("Cerrar"), null)
                        .show()
                    return@launch
                }
                showLocalArchiveFallback()
            } catch (e: Exception) {
                Timber.w(e, "Could not load cloud Presupuesto archive")
                showLocalArchiveFallback()
            }
        }
    }

    private fun showLocalArchiveFallback() {
        val files = PresupuestoPdfArchive.list(requireContext())
        if (files.isEmpty()) {
            toast("No hay presupuestos guardados en la nube ni en este dispositivo.")
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle(PresupuestoStrings.tr("Presupuestos guardados en este dispositivo"))
            .setItems(files.map { PresupuestoPdfArchive.displayName(it) }.toTypedArray()) { _, index ->
                openPdf(files[index])
            }
            .setNegativeButton(PresupuestoStrings.tr("Cerrar"), null)
            .show()
    }

    private fun share(channel: String) {
        if (channel == "SMS") {
            val textIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message(channel, includePdf = false))
            }
            startActivity(Intent.createChooser(textIntent, PresupuestoStrings.tr("Enviar por $channel")))
            toast("Elige la aplicación y confirma el envío.")
            return
        }

        val quote = archivedQuote
        if (quote == null) {
            val local = ensurePdf()
            if (local == null) {
                toast("El documento todavía no está archivado. Reintenta el archivo antes de compartirlo.")
                return
            }
            shareFiles(channel, listOf(local))
            return
        }

        val types = quote.documents.map { it.type }.ifEmpty { listOf("presupuesto") }
        scope?.launch {
            try {
                val files = types.map { type ->
                    PresupuestoApi.downloadQuote(requireContext(), quote.id, type)
                }
                shareFiles(channel, files)
            } catch (e: Exception) {
                Timber.w(e, "Could not download Presupuesto archive attachments")
                val local = ensurePdf()
                if (local != null) shareFiles(channel, listOf(local))
                else toast(e.message ?: "No se pudieron descargar los documentos.")
            }
        }
    }

    private fun shareFiles(channel: String, files: List<File>) {
        if (files.isEmpty()) {
            toast("No hay documentos para compartir.")
            return
        }
        val uris = files.map { pdfUri(it) }
        val multiple = uris.size > 1
        val intent = Intent(if (multiple) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, PresupuestoStrings.tr(
                if (chosenPackage == Package.COMPLETO) "Presupuesto + Garantía + Manual de Uso." else "Presupuesto."
            ))
            putExtra(Intent.EXTRA_TEXT, message(channel, includePdf = true))
            if (channel == "E-mail") putExtra(Intent.EXTRA_EMAIL, arrayOf(emailClient))
            if (multiple) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            else putExtra(Intent.EXTRA_STREAM, uris.first())
            clipData = ClipData.newUri(requireContext().contentResolver, "PDF", uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, PresupuestoStrings.tr("Enviar por $channel")))
        toast("Elige la aplicación y confirma el envío.")
    }

    companion object {
        private val DEEP_BLUE = Color.rgb(0x1D, 0x5F, 0xC2)
        private val BLUE = Color.rgb(0x2E, 0x7C, 0xE6)
        private val EMERALD = Color.rgb(0x10, 0xB9, 0x81)
        private val INK = Color.rgb(0x14, 0x22, 0x33)
        private val MUTED = Color.rgb(0x5B, 0x6B, 0x7C)
        private val LINE = Color.rgb(0xD8, 0xE2, 0xEC)
        private val SOFT = Color.rgb(0xF1, 0xF5, 0xF9)
        private val BLUE_SOFT = Color.rgb(0xE3, 0xEE, 0xFB)
        private val GREEN_SOFT = Color.rgb(0xE2, 0xF6, 0xEE)
        private val BG = Color.rgb(0xF6, 0xF8, 0xFB)

        private fun number(text: String): Double =
            text.filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull() ?: 0.0

        private fun money(value: Double): String {
            val format = NumberFormat.getNumberInstance(Locale("es", "ES"))
            format.maximumFractionDigits = 2
            return format.format(value)
        }

        private val COUNTRIES = listOf(
            Country("Argentina", "Ley N.º 24.240 — Defensa del Consumidor", "El documento incluye garantía legal, derecho a reparación y plazos claros de reclamo para el consumidor."),
            Country("Brasil", "Código de Defesa do Consumidor — Ley N.º 8.078/1990", "El documento respeta la garantía legal, la información clara y el derecho a reparación o reembolso."),
            Country("Bolivia", "Ley N.º 453 - Derechos de las Usuarias y los Usuarios y de las Consumidoras y los Consumidores", "Este documento se emite conforme a la Ley N.º 453. El cliente tiene derecho a información clara, trato digno, garantía del servicio y reclamo ante la autoridad competente."),
            Country("Chile", "Ley N.º 19.496 — Protección de los Derechos de los Consumidores", "El documento garantiza información veraz, garantía del servicio y derecho a reclamar por defectos o incumplimientos."),
            Country("Colombia", "Ley 1480 de 2011 — Estatuto del Consumidor", "El documento incluye garantía legal, información clara sobre precio y alcance, y derecho a efectividad de la garantía."),
            Country("Perú", "Código de Protección y Defensa del Consumidor — Ley N.º 29571", "El documento asegura información veraz, garantía del servicio y mecanismos de reclamo para el consumidor."),
            Country("Ecuador", "Ley Orgánica de Defensa del Consumidor", "El documento garantiza información clara, garantía del servicio y derecho a reclamar ante la autoridad competente."),
            Country("Paraguay", "Ley N.º 1334/98 — Defensa del Consumidor y del Usuario", "El documento incluye garantía, información clara y derecho a reclamar por servicios defectuosos."),
            Country("Uruguay", "Ley N.º 17.250 — Defensa del Consumidor", "El documento respeta la garantía legal, la información veraz y el derecho a reclamar."),
            Country("Venezuela", "Ley Orgánica de Precios Justos y Defensa al Consumidor", "El documento incluye precio claro, garantía del servicio y derecho a reclamar."),
            Country("Guyana", "Consumer Affairs Act — Guyana", "El documento incluye información clara, garantía del servicio y derecho a reclamar."),
            Country("Suriname", "Wet Consumentenbescherming — Suriname", "El documento incluye información clara, garantía del servicio y derecho a reclamar."),
            // North America
            Country("Canadá", "Normativa federal y provincial de protección al consumidor", "Incluye campos para alcance, precio total, impuestos, condiciones, garantías y aceptación. Verifica los requisitos provinciales aplicables."),
            Country("Estados Unidos", "Federal Trade Commission Act y normativa estatal aplicable", "Incluye campos para alcance, precio total, impuestos, condiciones, garantías y aceptación. Verifica los requisitos estatales y locales aplicables."),
            Country("México", "Ley Federal de Protección al Consumidor", "Incluye alcance del servicio, precio, condiciones, vigencia y garantías conforme a la normativa aplicable."),
            // Central America
            Country("Belice", "Consumer Protection Act", "Incluye información clara sobre el servicio, precio, condiciones y garantías; verifica los requisitos locales."),
            Country("Costa Rica", "Ley N.º 7472 — Promoción de la Competencia y Defensa Efectiva del Consumidor", "Incluye descripción, precio total, condiciones y garantías conforme a la normativa aplicable."),
            Country("El Salvador", "Ley de Protección al Consumidor", "Incluye descripción, precio, condiciones, plazo y garantías conforme a la normativa aplicable."),
            Country("Guatemala", "Ley de Protección al Consumidor y Usuario", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("Honduras", "Ley de Protección al Consumidor", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("Nicaragua", "Ley N.º 842 — Protección de los Derechos de las Personas Consumidoras y Usuarias", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("Panamá", "Ley N.º 45 de 2007 — Protección al Consumidor y Defensa de la Competencia", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            // Caribbean
            Country("Antigua y Barbuda", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Bahamas", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Barbados", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Cuba", "Normativa cubana de protección al consumidor", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Dominica", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("República Dominicana", "Ley N.º 358-05 — Protección de los Derechos del Consumidor o Usuario", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("Granada", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Haití", "Normativa haitiana de protección al consumidor", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Jamaica", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("San Cristóbal y Nieves", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Santa Lucía", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("San Vicente y las Granadinas", "Consumer Protection Act", "Incluye descripción, precio, condiciones y garantías; verifica la normativa local aplicable."),
            Country("Trinidad y Tobago", "Consumer Protection and Safety Act", "Incluye descripción, precio, condiciones y garantías conforme a la normativa aplicable."),
            Country("Otro", "Normativa local de defensa del consumidor", "El documento se adapta a la normativa local de defensa del consumidor vigente en tu país.")
        )

        private val TRADES = listOf(
            "Aire Acondicionado", "Electricista", "Plomero / Fontanero",
            "Técnico en Refrigeración", "Instalador de Gas",
            "Instalador de Energía Solar", "Cámaras / Alarmas",
            "Albañil / Constructor", "Carpintero", "Herrería / Vidriería",
            "Mecánico / Taller", "Servicio Técnico", "Fumigación",
            "Salón de Belleza / Barbería", "Limpieza / Empleada Doméstica",
            "Jardinería / Piscina", "Fotógrafo / Videógrafo",
            "Entrenador Personal / Catering"
        )

        private fun s(name: String, price: Double) = Service(name, price)

        private val SERVICES: Map<String, List<Service>> = mapOf(
            "Electricista" to listOf(s("Instalación de tablero", 92000.0), s("Punto de luz", 18000.0), s("Instalación de ventilador", 35000.0), s("Cambio de cableado", 76000.0), s("Diagnóstico de falla", 22000.0)),
            "Aire Acondicionado" to listOf(s("Instalación de split", 95000.0), s("Mantenimiento", 28000.0), s("Carga de gas", 42000.0), s("Reparación de compresor", 68000.0)),
            "Plomero / Fontanero" to listOf(s("Reparación de fuga", 25000.0), s("Instalación de grifería", 32000.0), s("Destape de cañería", 38000.0), s("Instalación de tanque", 72000.0)),
            "Técnico en Refrigeración" to listOf(s("Reparación de heladera", 45000.0), s("Cambio de termostato", 30000.0), s("Mantenimiento de freezer", 35000.0), s("Carga de refrigerante", 48000.0)),
            "Instalador de Gas" to listOf(s("Instalación de calefón", 78000.0), s("Revisión de fuga de gas", 35000.0), s("Instalación de cocina", 42000.0), s("Habilitación de gas", 55000.0)),
            "Instalador de Energía Solar" to listOf(s("Instalación de panel solar", 180000.0), s("Mantenimiento de paneles", 45000.0), s("Instalación de inversor", 95000.0), s("Diagnóstico de sistema", 30000.0)),
            "Cámaras / Alarmas" to listOf(s("Instalación de cámara", 48000.0), s("Kit de 4 cámaras", 145000.0), s("Instalación de alarma", 62000.0), s("Mantenimiento de sistema", 28000.0)),
            "Albañil / Constructor" to listOf(s("Revoque de pared", 55000.0), s("Construcción de muro", 125000.0), s("Colocación de cerámica", 68000.0), s("Reparación de techo", 88000.0)),
            "Carpintero" to listOf(s("Mueble a medida", 135000.0), s("Reparación de puerta", 32000.0), s("Instalación de placard", 98000.0), s("Lustrado de mueble", 38000.0)),
            "Herrería / Vidriería" to listOf(s("Reja a medida", 95000.0), s("Colocación de vidrio", 42000.0), s("Portón de hierro", 165000.0), s("Reparación de ventana", 30000.0)),
            "Mecánico / Taller" to listOf(s("Service completo", 65000.0), s("Cambio de frenos", 52000.0), s("Diagnóstico computarizado", 22000.0), s("Cambio de correa", 48000.0)),
            "Servicio Técnico" to listOf(s("Reparación de lavarropas", 38000.0), s("Reparación de TV", 42000.0), s("Mantenimiento de PC", 28000.0), s("Diagnóstico técnico", 18000.0)),
            "Fumigación" to listOf(s("Fumigación de casa", 45000.0), s("Control de cucarachas", 32000.0), s("Control de roedores", 48000.0), s("Fumigación de jardín", 38000.0)),
            "Salón de Belleza / Barbería" to listOf(s("Corte + peinado", 18000.0), s("Manicura completa", 22000.0), s("Coloración", 45000.0), s("Barbería + afeitado", 20000.0)),
            "Limpieza / Empleada Doméstica" to listOf(s("Limpieza profunda", 55000.0), s("Limpieza semanal", 35000.0), s("Limpieza post-obra", 78000.0), s("Limpieza de tapizados", 42000.0)),
            "Jardinería / Piscina" to listOf(s("Mantenimiento de piscina", 42000.0), s("Corte de césped", 22000.0), s("Limpieza de piscina", 35000.0), s("Poda de árboles", 48000.0)),
            "Fotógrafo / Videógrafo" to listOf(s("Sesión de fotos", 85000.0), s("Cobertura de evento", 145000.0), s("Video de evento", 125000.0), s("Edición de fotos", 32000.0)),
            "Entrenador Personal / Catering" to listOf(s("Plan de entrenamiento", 38000.0), s("Sesión personal", 25000.0), s("Catering para 20 personas", 145000.0), s("Clase grupal", 30000.0))
        )
    }
}

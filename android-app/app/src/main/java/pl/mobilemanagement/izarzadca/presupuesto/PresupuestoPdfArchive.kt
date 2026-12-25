package pl.mobilemanagement.izarzadca.presupuesto

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Device-local PDF archive. It does not pretend to sync with the server. */
object PresupuestoPdfArchive {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val LEFT = 48f
    private const val RIGHT = 547f
    private const val CONTENT_WIDTH = RIGHT - LEFT

    fun create(context: Context, data: Map<String, Any?>, packageName: String, transactionId: String): File {
        val company = data.text("company")
        val client = data.text("client")
        val trade = data.text("trade")
        val country = data.text("country")
        val law = data.text("countryLaw")
        val money = DecimalFormat("#,##0.00", java.text.DecimalFormatSymbols(Locale("es", "ES")))
        val services = (data["services"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
        val serviceLines = if (services.isEmpty()) listOf("Servicios: según el alcance acordado.") else services.map {
            "• ${it["name"] ?: "Servicio"} — $ ${money.format((it["price"] as? Number)?.toDouble() ?: 0.0)}"
        }
        val pages = listOf(
            "PRESUPUESTO" to listOf(
                "Empresa: $company",
                "Identificación fiscal: ${data.text("taxId")}",
                "Cliente: $client",
                "E-mail cliente: ${data.text("emailClient")}",
                "WhatsApp: ${data.text("whatsapp")}",
                "Dirección: ${data.text("address")}",
                "Oficio: $trade",
                "País: $country",
                "Documento: ${data.text("docNumber")}",
                "Fecha: ${data.text("date")}",
                "Fecha de instalación: ${data.text("installDate")}",
                "",
                "DETALLE DEL SERVICIO",
                *serviceLines.toTypedArray(),
                "",
                "Mano de obra: $ ${money.format(data.amount("labor"))}",
                "Materiales: $ ${money.format(data.amount("materials"))}",
                "Descuento: $ ${money.format(data.amount("discount"))}",
                "TOTAL: $ ${money.format(data.amount("total"))}",
                "Forma de pago: ${data.text("paymentMethod")}",
                "",
                "Normativa indicada para el país:",
                law
            ),
            "GARANTÍA DEL SERVICIO" to listOf(
                "Proveedor: $company",
                "Cliente: $client",
                "Servicio: $trade",
                "Documento: ${data.text("docNumber")}",
                "",
                "Alcance cubierto",
                "La garantía se refiere a los trabajos y materiales descritos en el presupuesto aceptado.",
                "",
                "Condiciones",
                "El plazo, la cobertura y las exclusiones serán los acordados por escrito entre proveedor y cliente y los establecidos por la normativa aplicable.",
                "",
                "Conserva este documento y cualquier comprobante relacionado con el servicio.",
                "",
                "Marco normativo indicado:",
                law
            ),
            "MANUAL DE USO Y MANTENIMIENTO" to listOf(
                "Proveedor: $company",
                "Cliente: $client",
                "Servicio: $trade",
                "Dirección: ${data.text("address")}",
                "",
                "Recomendaciones generales",
                "• Sigue las instrucciones del fabricante de los equipos y materiales instalados.",
                "• No manipules instalaciones eléctricas, de gas o equipos técnicos si no estás cualificado.",
                "• Conserva facturas, garantías y registros de mantenimiento.",
                "• Solicita una revisión profesional si detectas fugas, olores, calentamiento o funcionamiento anómalo.",
                "• Respeta los intervalos de mantenimiento indicados por el fabricante.",
                "",
                "Para consultas sobre el trabajo, contacta con el proveedor: $company.",
                "",
                "Paquete: $packageName",
                "Transacción: $transactionId"
            )
        )

        val document = PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                drawPage(document, index + 1, page.first, page.second, company, transactionId)
            }
            val directory = File(context.filesDir, "offers_quotes")
            if (!directory.exists() && !directory.mkdirs()) {
                throw IllegalStateException("No se pudo crear el archivo local de documentos.")
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeNumber = data.text("docNumber").replace(Regex("[^A-Za-z0-9_-]"), "_").take(32)
            val file = File(directory, "quote_${safeNumber}_$stamp.pdf")
            FileOutputStream(file).use { document.writeTo(it) }
            return file
        } finally {
            document.close()
        }
    }

    fun list(context: Context): List<File> =
        File(context.filesDir, "offers_quotes")
            .listFiles { file -> file.isFile && file.extension.equals("pdf", true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun displayName(file: File): String =
        file.nameWithoutExtension.removePrefix("quote_").replace('_', ' ')

    private fun drawPage(document: PdfDocument, pageNumber: Int, heading: String, paragraphs: List<String>, company: String, transactionId: String) {
        val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        val page = document.startPage(info)
        val canvas = page.canvas
        val blue = android.graphics.Color.rgb(29, 95, 194)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 21f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = blue
            textSize = 16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(35, 45, 60)
            textSize = 11.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.GRAY
            textSize = 8.5f
        }
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 88f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blue })
        canvas.drawText("ServiceApp · OFFERS & QUOTES", LEFT, 34f, titlePaint)
        canvas.drawText(heading, LEFT, 65f, Paint(titlePaint).apply { textSize = 15f })
        canvas.drawText(company, LEFT, 112f, headingPaint)
        var y = 145f
        paragraphs.forEach { paragraph ->
            if (paragraph.isEmpty()) {
                y += 8f
            } else {
                wrap(paragraph, bodyPaint, CONTENT_WIDTH).forEach lineLoop@{ line ->
                    if (y > 770f) return@lineLoop
                    canvas.drawText(line, LEFT, y, bodyPaint)
                    y += 17f
                }
            }
        }
        canvas.drawLine(LEFT, 800f, RIGHT, 800f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.LTGRAY
            strokeWidth = 0.8f
        })
        canvas.drawText("Transacción: $transactionId", LEFT, 818f, footerPaint)
        canvas.drawText("Página $pageNumber", RIGHT - 55f, 818f, footerPaint)
        document.finishPage(page)
    }

    private fun wrap(text: String, paint: Paint, width: Float): List<String> {
        val result = mutableListOf<String>()
        var line = ""
        text.split(Regex("\\s+")).forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && paint.measureText(candidate) > width) {
                result += line
                line = word
            } else line = candidate
        }
        if (line.isNotEmpty()) result += line
        return result
    }

    private fun Map<String, Any?>.text(key: String): String = this[key]?.toString().orEmpty()
    private fun Map<String, Any?>.amount(key: String): Double = (this[key] as? Number)?.toDouble() ?: 0.0
}

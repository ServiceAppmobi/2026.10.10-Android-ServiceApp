package pl.mobilemanagement.izarzadca.tabs.profile.promote

import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.widget.FrameLayout
import android.os.*
import android.view.Gravity
import android.view.View
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.JsonObject
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*
import com.stripe.android.PaymentConfiguration
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult
import kotlinx.coroutines.*
import retrofit2.adapter.rxjava.HttpException
import pl.mobilemanagement.izarzadca.App
import pl.mobilemanagement.izarzadca.BuildConfig
import pl.mobilemanagement.izarzadca.R
import pl.mobilemanagement.izarzadca.common.user.profile.UserProfile
import pl.mobilemanagement.izarzadca.common.di.api.UnauthorizedApi
import pl.mobilemanagement.izarzadca.common.model.api.DistanceArea
import pl.mobilemanagement.izarzadca.common.model.api.SimpleServiceModel
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi
import pl.mobilemanagement.izarzadca.tabs.profile.api.ServiceAreaUpdateRequest
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateProviderApiModel
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateUserApiModel
import pl.mobilemanagement.izarzadca.common.user.profile.UserService
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.service.model.ServiceModel
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.max

/** Four-step promotion campaign flow matching the iOS API and payment rules. */
class PromotionWizardActivity : AppCompatActivity() {
    @Inject lateinit var api: PromotionApi
    @Inject lateinit var userService: UserService
    @Inject lateinit var unauthorizedApi: UnauthorizedApi
    @Inject lateinit var profileApi: ProfileApi
    private lateinit var paymentSheet: PaymentSheet
    private lateinit var root: LinearLayout
    private lateinit var stickyFooter: LinearLayout
    private lateinit var mapView: MapView
    private var googleMap: GoogleMap? = null
    private var providerLatLng: LatLng? = null
    private var audienceRadiusKm = 10.0
    private var scope: CoroutineScope? = null
    private var profile: UserProfile? = null
    private var services: List<ServiceModel> = emptyList()
    private var selectedService = 0
    private var step = 1
    private var audienceCount = 0
    private var selectedRecipients = 10
    private var policyMin = 10
    private var quoteMin = 10
    private var minTotalMinor = 0L
    private var unitAmountMinor = 0L
    private var totalMinor = 0L
    private var currency = "EUR"
    private var decimals = 2
    private var priceId = ""
    private var paymentRequired = true
    private var paymentAvailable = true
    private var quoteValid = false
    private var campaignId = ""
    private var checkoutSecret = ""
    private var checkoutKey = UUID.randomUUID().toString()
    private val handler = Handler(Looper.getMainLooper())
    private var pixPoll: Runnable? = null
    private val navy = Color.rgb(22,65,148)
    private val blue = Color.rgb(63,156,255)
    private val cyan = Color.rgb(102,200,250)
    private val ink = Color.rgb(15,23,42)
    private val muted = Color.rgb(100,116,139)
    private val line = Color.rgb(226,232,240)
    private val pale = Color.rgb(248,250,252)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.component.inject(this)
        paymentSheet = PaymentSheet(this, ::onPaymentSheetResult)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        root = LinearLayout(this).apply { orientation=1; setPadding(dp(16),dp(12),dp(16),dp(8)); setBackgroundColor(pale) }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        stickyFooter = LinearLayout(this).apply { orientation=1; setPadding(dp(16),dp(10),dp(16),dp(12)); setBackgroundColor(Color.WHITE); elevation=dp(12).toFloat() }
        val screen = LinearLayout(this).apply { orientation=1; setBackgroundColor(pale); addView(scroll,LinearLayout.LayoutParams(-1,0,1f)); addView(stickyFooter,LinearLayout.LayoutParams(-1,-2)) }
        setContentView(screen)
        mapView = MapView(this)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { map ->
            googleMap = map
            map.uiSettings.isMapToolbarEnabled = false
            map.uiSettings.isRotateGesturesEnabled = false
            map.uiSettings.isTiltGesturesEnabled = false
            map.mapType = GoogleMap.MAP_TYPE_NORMAL
            refreshMapOverlay()
        }
        loading("Ładowanie promocji…")
        scope?.launch {
            try {
                profile = withContext(Dispatchers.IO) { userService.getProfileFromApi().toBlocking().first() }
                services = profile?.providedServices.orEmpty().filter { !it.serviceId.isNullOrBlank() }
                profile?.let { p ->
                    if (p.lat.isFinite() && p.lng.isFinite() && (kotlin.math.abs(p.lat) > 0.0001 || kotlin.math.abs(p.lng) > 0.0001)) {
                        providerLatLng = LatLng(p.lat, p.lng)
                    } else resolveProviderLocation(p)
                }
                if (services.isEmpty()) { error("Dodaj co najmniej jedną usługę w profilu."); return@launch }
                loadPolicyAudience()
                render()
            } catch (e: Exception) { error(e.message ?: getString(R.string.unknown_error)) }
        }
    }

    override fun onResume() { super.onResume(); if (::mapView.isInitialized) mapView.onResume() }
    override fun onPause() { if (::mapView.isInitialized) mapView.onPause(); super.onPause() }
    override fun onLowMemory() { super.onLowMemory(); if (::mapView.isInitialized) mapView.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); if (::mapView.isInitialized) mapView.onSaveInstanceState(outState) }

    override fun onDestroy() {
        if (::mapView.isInitialized) mapView.onDestroy()
        pixPoll?.let(handler::removeCallbacks)
        scope?.cancel()
        super.onDestroy()
    }

    private suspend fun loadPolicyAudience() = withContext(Dispatchers.IO) {
        val p=api.getPolicy().toBlocking().first()
        policyMin=max(10,int(p,"minRecipients","minimumRecipients","minCustomerCount") ?: 10)
        minTotalMinor=long(p,"minimumTotalAmountMinor","minTotalAmountMinor") ?: 0L
        unitAmountMinor=long(p,"unitAmountMinor","pricePerRecipientMinor") ?: 0L
        currency=str(p,"currency")?.uppercase(Locale.ROOT) ?: currency
        decimals=max(0,int(p,"currencyDecimals") ?: 2)
        paymentRequired=bool(p,"paymentRequired") ?: true
        paymentAvailable=bool(p,"paymentAvailable") ?: true
        val a=api.getAudience().toBlocking().first()
        audienceCount=max(0,int(a,"recipientCount","eligibleCustomers","eligibleCount","potentialCustomers","potentialCustomerCount","customerCount","count","total") ?: 0)
        policyMin=max(policyMin,int(a,"minRecipients","minimumRecipients") ?: 10)
        audienceRadiusKm = num(a,"radiusKm","distanceKm","areaKm","rangeKm")?.takeIf { it > 0 } ?: profile?.companyBusinessArea?.filter(Char::isDigit)?.toDoubleOrNull() ?: audienceRadiusKm
        val lat = num(a,"latitude","lat","providerLatitude")
        val lng = num(a,"longitude","lng","providerLongitude")
        if (lat != null && lng != null && (kotlin.math.abs(lat) > 0.0001 || kotlin.math.abs(lng) > 0.0001)) providerLatLng = LatLng(lat,lng)
        selectedRecipients=max(effectiveMin,minOf(max(effectiveMin,audienceCount),1000))
    }

    private val effectiveMinimumTotalMinor: Long
        get() = if (minTotalMinor > 0L) minTotalMinor else when (currency.uppercase(Locale.ROOT)) {
            "EUR", "USD", "CAD", "GBP" -> 250L
            "PLN" -> 1000L
            "MXN" -> 5000L
            else -> 0L // BRL must use the server-provided minimum; never guess it.
        }

    private val effectiveMin:Int get() {
        var n=max(10,max(policyMin,quoteMin))
        val floor = effectiveMinimumTotalMinor
        if(paymentRequired && unitAmountMinor>0 && floor>0) n=max(n,ceil(floor.toDouble()/unitAmountMinor).toInt())
        return n
    }

    private fun render() {
        root.removeAllViews()
        stickyFooter.removeAllViews()
        root.addView(buildMapCard())
        root.addView(card {
            background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(navy,blue)).apply{cornerRadius=dp(20).toFloat()}
            addView(label("Promuj swoje usługi",20,true,Color.WHITE))
            addView(label("Krok " + step + " z 4  ·  " + (step*25) + "%",12,true,Color.WHITE))
            addView(ProgressBar(this@PromotionWizardActivity,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=100;progress=step*25;progressTintList=android.content.res.ColorStateList.valueOf(cyan)
            },LinearLayout.LayoutParams(-1,dp(6)))
        })
        when(step) {
            1 -> {
                root.addView(card {
                    addView(label("1. Wybierz usługę",17,true,ink))
                    addView(label("Wybierz usługę zarejestrowaną na koncie dostawcy.",13,false,muted))
                    val spinner=Spinner(this@PromotionWizardActivity)
                    spinner.adapter=ArrayAdapter(this@PromotionWizardActivity,android.R.layout.simple_spinner_dropdown_item,services.map{it.name ?: it.serviceId})
                    spinner.setSelection(selectedService.coerceIn(0,services.lastIndex))
                    spinner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
                        override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
                        override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:android.view.View?,position:Int,id:Long){selectedService=position;quoteValid=false}
                    }
                    addView(spinner)
                    addView(label("Promocja użyje obszaru usług zapisanego w profilu.",12,false,muted))
                })
                stickyFooter.addView(primary("Przejdź do kroku 2"){step=2;render()})
            }
            2 -> {
                root.addView(card {
                    addView(label("2. Potencjalni klienci",17,true,ink))
                    addView(label(audienceCount.toString(),34,true,navy))
                    addView(label("zweryfikowanych odbiorców w Twoim obszarze usług",13,false,muted))
                    addView(label("Minimalna liczba odbiorców: " + effectiveMin,13,true,navy))
                    if(audienceCount<effectiveMin){
                        addView(label("Obecny obszar jest za mały. Zwiększ obszar usług, a następnie ponów sprawdzenie.",13,true,Color.rgb(146,64,14)))
                        addView(primary("Zmień obszar usług"){ openServiceAreaPicker() })
                    }
                    addView(outline("Odśwież odbiorców"){
                        scope?.launch{try{loading("Sprawdzanie…");loadPolicyAudience();render()}catch(e:Exception){error(e.message ?: "Błąd pobierania odbiorców")}}
                    })
                })
                stickyFooter.addView(primary("Dalej",audienceCount>=effectiveMin){
                    if(audienceCount<effectiveMin) error("Potrzebujesz co najmniej " + effectiveMin + " odbiorców.")
                    else{step=3;quoteValid=false;render();loadQuote()}
                })
                stickyFooter.addView(outline("Wstecz"){step=1;render()})
            }
            3 -> {
                root.addView(card {
                    addView(label("3. Grupa docelowa",17,true,ink))
                    addView(label("Liczba odbiorców: " + selectedRecipients,24,true,navy))
                    val seek=SeekBar(this@PromotionWizardActivity).apply{
                        max=max(0,audienceCount-effectiveMin)
                        progress=(selectedRecipients-effectiveMin).coerceIn(0,max)
                        progressTintList=android.content.res.ColorStateList.valueOf(blue)
                    }
                    seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                        override fun onProgressChanged(sb:SeekBar?,p:Int,user:Boolean){if(user){selectedRecipients=effectiveMin+p;quoteValid=false;render()}}
                        override fun onStartTrackingTouch(sb:SeekBar?){}
                        override fun onStopTrackingTouch(sb:SeekBar?){}
                    })
                    addView(seek)
                    addView(label("Zakres: " + effectiveMin + "–" + audienceCount,12,false,muted))
                    addView(label(if(quoteValid)"Wycena serwera: "+money(totalMinor)+" "+currency else "Wymagana wycena serwera",14,true,navy))
                    if(!quoteValid)addView(outline("Przelicz cenę"){loadQuote()})
                })
                stickyFooter.addView(primary("Przejdź do płatności",audienceCount>=effectiveMin){if(audienceCount<effectiveMin)error("Za mało odbiorców.")else{step=4;render();loadQuote()}})
                stickyFooter.addView(outline("Wstecz"){step=2;render()})
            }
            else -> {
                root.addView(card {
                    addView(label("4. Podsumowanie i płatność",17,true,ink))
                    addView(label(services.getOrNull(selectedService)?.name ?: "Usługa",15,true,navy))
                    addView(label(selectedRecipients.toString()+" odbiorców",13,false,muted))
                    addView(label("Obszar usług: "+(profile?.companyBusinessArea ?: "—"),13,false,muted))
                    addView(label(if(paymentRequired)money(totalMinor)+" "+currency else "Bezpłatna promocja",25,true,navy))
                    if(!paymentAvailable && paymentRequired)addView(label("Płatności są chwilowo niedostępne.",13,true,Color.RED))
                })
                stickyFooter.addView(primary(if(paymentRequired)"Zapłać i wyślij" else "Wyślij bezpłatną promocję",paymentAvailable || !paymentRequired){checkout()})
                stickyFooter.addView(outline("Wstecz"){step=3;render()})
            }
        }
        stickyFooter.addView(outline("Anuluj"){confirmCancelPromotion()})
    }


    private fun buildMapCard(): View {
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(18).toFloat(); setStroke(dp(1), line) }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(148)).apply { bottomMargin = dp(12) }
        }
        (mapView.parent as? android.view.ViewGroup)?.removeView(mapView)
        frame.addView(mapView, FrameLayout.LayoutParams(-1, -1))
        val area = TextView(this).apply {
            text = "Obszar usług · " + (profile?.companyBusinessArea?.takeIf { it.isNotBlank() } ?: (audienceRadiusKm.toInt().toString() + " km"))
            textSize = 12f
            setTextColor(navy)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat(); setStroke(dp(1), line) }
            elevation = dp(4).toFloat()
            setOnClickListener { openServiceAreaPicker() }
        }
        frame.addView(area, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin=dp(10); bottomMargin=dp(10) })
        refreshMapOverlay()
        return frame
    }

    private fun refreshMapOverlay() {
        val map = googleMap ?: return
        val center = providerLatLng ?: return
        map.clear()
        map.addMarker(MarkerOptions().position(center).title("Twoja lokalizacja"))
        map.addCircle(CircleOptions().center(center).radius(audienceRadiusKm.coerceAtLeast(1.0) * 1000.0)
            .strokeColor(Color.rgb(38,112,220)).strokeWidth(dp(2).toFloat())
            .fillColor(Color.argb(48,63,156,255)))
        val zoom = when {
            audienceRadiusKm <= 5 -> 12f
            audienceRadiusKm <= 15 -> 11f
            audienceRadiusKm <= 30 -> 10f
            else -> 9f
        }
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, zoom))
    }

    private fun resolveProviderLocation(p: UserProfile) {
        val address = listOf(p.street,p.number,p.postalCode,p.city,p.country).filter { !it.isNullOrBlank() }.joinToString(", ")
        if (address.isBlank() || !Geocoder.isPresent()) return
        scope?.launch {
            try {
                @Suppress("DEPRECATION")
                val point = withContext(Dispatchers.IO) {
                    Geocoder(this@PromotionWizardActivity,Locale.getDefault()).getFromLocationName(address,1)?.firstOrNull()
                }
                if (point != null) {
                    providerLatLng = LatLng(point.latitude,point.longitude)
                    refreshMapOverlay()
                }
            } catch (_:Exception) { }
        }
    }

    private fun openServiceAreaPicker() {
        scope?.launch {
            try {
                loading("Pobieranie obszarów usług…")
                val areas = withContext(Dispatchers.IO) { unauthorizedApi.getDistanceArea().toBlocking().first() }
                val current = withContext(Dispatchers.IO) { userService.getProfileFromApi().toBlocking().first() }
                if (areas.isNullOrEmpty()) throw IllegalStateException("Brak dostępnych obszarów usług.")
                val labels = areas.map { it.value ?: it.id.toString() }.toTypedArray()
                val selected = areas.indexOfFirst { it.id == current.companyBusinessAreaId }
                AlertDialog.Builder(this@PromotionWizardActivity)
                    .setTitle("Wybierz obszar usług")
                    .setSingleChoiceItems(labels, selected) { dialog, which ->
                        dialog.dismiss()
                        val chosen = areas[which]
                        scope?.launch {
                            try {
                                loading("Zapisywanie obszaru usług…")
                                withContext(Dispatchers.IO) {
                                    try {
                                        profileApi.updateServiceArea(ServiceAreaUpdateRequest(chosen.id, chosen.value)).toBlocking().first()
                                    } catch (saveError: Exception) {
                                        if (saveError is HttpException && saveError.code() == 401) throw saveError
                                        val base = UpdateUserApiModel(current.name,current.lastName,current.email,current.street,
                                            current.number,current.postalCode,current.city,current.countryId,current.phone)
                                        val unique = linkedMapOf<String,SimpleServiceModel>()
                                        current.providedServices?.forEach { service ->
                                            if (service?.serviceId?.isNotBlank() == true) unique[service.serviceId.trim()] = SimpleServiceModel(service.serviceId.trim())
                                        }
                                        val legacy = UpdateProviderApiModel(base,current.companyName,current.nip,current.companyDescription,
                                            chosen.id,ArrayList(unique.values))
                                        profileApi.updateProviderUserData(legacy).toBlocking().first()
                                    }
                                    userService.getProfileFromApi().toBlocking().first()
                                }.also { updated -> profile = updated }
                                providerLatLng = profile?.let { p ->
                                    if (kotlin.math.abs(p.lat) > 0.0001 || kotlin.math.abs(p.lng) > 0.0001) LatLng(p.lat,p.lng) else null
                                }
                                loadPolicyAudience()
                                render()
                            } catch (e: Exception) {
                                error(e.message ?: "Nie udało się zapisać obszaru usług.")
                            }
                        }
                    }
                    .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.dismiss(); render() }
                    .show()
            } catch (e: Exception) {
                error(e.message ?: "Nie udało się pobrać obszarów usług.")
            }
        }
    }

    private fun loadQuote(){
        scope?.launch{try{
            loading("Obliczanie ceny…")
            val q=withContext(Dispatchers.IO){api.getQuote(mapOf("recipientCount" to max(effectiveMin,selectedRecipients))).toBlocking().first()}
            totalMinor=long(q,"totalAmountMinor","amountMinor","amountCents","amount") ?: 0L
            currency=str(q,"currency")?.uppercase(Locale.ROOT) ?: currency
            decimals=max(0,int(q,"currencyDecimals","decimals") ?: 2)
            priceId=str(q,"priceId","stripePriceId") ?: ""
            paymentRequired=bool(q,"paymentRequired") ?: (totalMinor>0)
            paymentAvailable=bool(q,"paymentAvailable") ?: true
            minTotalMinor=long(q,"minimumTotalAmountMinor","minTotalAmountMinor") ?: minTotalMinor
            unitAmountMinor=long(q,"unitAmountMinor","pricePerRecipientMinor")
                ?: if(totalMinor>0L && selectedRecipients>0) max(1L,totalMinor/selectedRecipients) else unitAmountMinor
            quoteMin=max(10,int(q,"minRecipients","minimumRecipients") ?: 10)
            if (selectedRecipients < effectiveMin && audienceCount >= effectiveMin) {
                selectedRecipients = effectiveMin
                quoteValid = false
                loadQuote()
                return@launch
            }
            quoteValid=true;render()
        }catch(e:Exception){quoteValid=false;error(e.message ?: "Nie udało się pobrać wyceny")}}
    }

    private suspend fun submitCheckout(allowConflictRetry: Boolean): JsonObject {
        val body = linkedMapOf<String,Any>(
            "serviceId" to services[selectedService].serviceId,
            "recipientCount" to selectedRecipients,
            "expectedTotalAmountMinor" to totalMinor,
            "expectedCurrency" to currency.lowercase(Locale.ROOT),
            "expectedPaymentRequired" to paymentRequired,
            "idempotencyKey" to checkoutKey)
        if (priceId.isNotBlank()) body["expectedPriceId"] = priceId
        try {
            return withContext(Dispatchers.IO) { api.checkout(body).toBlocking().first() }
        } catch (e: HttpException) {
            if (e.code() != 409 || !allowConflictRetry) throw e
            val raw = e.response()?.errorBody()?.string().orEmpty()
            val conflict = try { com.google.gson.JsonParser.parseString(raw).asJsonObject } catch (_: Exception) { null }
            val conflictId = str(conflict,"campaignId","pendingCampaignId","activeCampaignId","promotionCampaignId")
            if (!conflictId.isNullOrBlank()) {
                withContext(Dispatchers.IO) { api.cancel(conflictId).toBlocking().first() }
            }
            val q = withContext(Dispatchers.IO) {
                api.getQuote(mapOf("recipientCount" to max(effectiveMin,selectedRecipients))).toBlocking().first()
            }
            totalMinor = long(q,"totalAmountMinor","amountMinor","amountCents","amount") ?: totalMinor
            currency = str(q,"currency")?.uppercase(Locale.ROOT) ?: currency
            decimals = max(0,int(q,"currencyDecimals","decimals") ?: decimals)
            priceId = str(q,"priceId","stripePriceId") ?: priceId
            paymentRequired = bool(q,"paymentRequired") ?: (totalMinor > 0)
            paymentAvailable = bool(q,"paymentAvailable") ?: paymentAvailable
            minTotalMinor = long(q,"minimumTotalAmountMinor","minTotalAmountMinor") ?: minTotalMinor
            unitAmountMinor = long(q,"unitAmountMinor","pricePerRecipientMinor") ?: unitAmountMinor
            quoteMin = max(10,int(q,"minRecipients","minimumRecipients") ?: quoteMin)
            if (selectedRecipients < effectiveMin && audienceCount >= effectiveMin) {
                selectedRecipients = effectiveMin
                val refreshed = withContext(Dispatchers.IO) {
                    api.getQuote(mapOf("recipientCount" to selectedRecipients)).toBlocking().first()
                }
                totalMinor = long(refreshed,"totalAmountMinor","amountMinor","amountCents","amount") ?: totalMinor
                currency = str(refreshed,"currency")?.uppercase(Locale.ROOT) ?: currency
                priceId = str(refreshed,"priceId","stripePriceId") ?: priceId
            }
            quoteValid = true
            checkoutKey = UUID.randomUUID().toString()
            Toast.makeText(this@PromotionWizardActivity,"Wycena została odświeżona. Ponawiam przygotowanie kampanii…",Toast.LENGTH_LONG).show()
            return submitCheckout(false)
        }
    }

    private fun checkout(){
        if(!quoteValid){loadQuote();return}
        if(audienceCount<effectiveMin || selectedRecipients<effectiveMin){error("Liczba odbiorców jest poniżej minimum.");return}
        scope?.launch{try{
            loading("Przygotowywanie kampanii…")
            checkoutKey=UUID.randomUUID().toString()
            val result=submitCheckout(true)
            campaignId=str(result,"campaignId","promotionCampaignId","id") ?: ""
            checkoutSecret=str(result,"clientSecret","paymentIntentClientSecret") ?: ""
            val status=str(result,"status")?.lowercase(Locale.ROOT).orEmpty()
            if(bool(result,"paymentRequired")==false || bool(result,"feeWaived")==true || status in setOf("paid","succeeded","active","completed")){verifyAndFinish();return@launch}
            if(campaignId.isBlank())throw IllegalStateException("Serwer nie zwrócił identyfikatora kampanii.")
            if(currency=="BRL")AlertDialog.Builder(this@PromotionWizardActivity).setTitle("Metoda płatności").setMessage("Wybierz PIX lub kartę.")
                .setPositiveButton("PIX"){_,_->pixForm()}.setNegativeButton("Karta"){_,_->stripe(result)}
                .setNeutralButton("Anuluj"){_,_->cancelCampaign()}.show()
            else stripe(result)
        }catch(e:Exception){error(e.message ?: getString(R.string.unknown_error))}}
    }
    private fun confirmCancelPromotion() {
        if (campaignId.isBlank()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle("Anulować nieopłaconą promocję?")
            .setMessage("Bieżąca kampania zostanie wycofana. Będziesz mógł zmienić usługę, obszar lub liczbę odbiorców.")
            .setPositiveButton("Anuluj płatność i zmień promocję") { _, _ -> cancelCampaign() }
            .setNegativeButton("Wróć do promocji", null)
            .show()
    }

    override fun onBackPressed() {
        if (campaignId.isNotBlank()) confirmCancelPromotion()
        else if (step > 1) { step--; render() }
        else super.onBackPressed()
    }

    private fun stripe(json:JsonObject){
        val key=str(json,"publishableKey","stripePublishableKey") ?: BuildConfig.STRIPE_PUBLISHABLE_KEY
        if(checkoutSecret.isBlank()){error(str(json,"message","detail") ?: "Brak klucza płatności.");return}
        try{
            PaymentConfiguration.init(applicationContext,key)
            val customer=json.getAsJsonObject("customer")
            val cid=str(json,"customerId") ?: customer?.let{str(it,"id","customerId")}
            val eph=str(json,"ephemeralKeySecret") ?: customer?.let{str(it,"ephemeralKeySecret")}
            val cfg=if(!cid.isNullOrBlank() && !eph.isNullOrBlank())PaymentSheet.Configuration(getString(R.string.app_name),PaymentSheet.CustomerConfiguration(cid,eph))
                else PaymentSheet.Configuration(getString(R.string.app_name))
            paymentSheet.presentWithPaymentIntent(checkoutSecret,cfg)
        }catch(e:Exception){error(e.message ?: "Nie udało się uruchomić Stripe.")}
    }

    private fun pixForm(){
        val box=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(8),dp(20),0)}
        val name=EditText(this).apply{hint="Imię i nazwisko / firma";setText(profile?.companyName ?: profile?.name ?: "")}
        val email=EditText(this).apply{hint="E-mail";inputType=33;setText(profile?.email ?: "")}
        val tax=EditText(this).apply{hint="CPF/CNPJ (cyfry)";inputType=2}
        box.addView(name);box.addView(email);box.addView(tax)
        val d=AlertDialog.Builder(this).setTitle("Dane płatnika PIX").setView(box).setPositiveButton("Utwórz PIX",null).setNegativeButton("Anuluj"){_,_->cancelCampaign()}.create()
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=name.text.toString().trim();val e=email.text.toString().trim();val t=tax.text.toString().filter(Char::isDigit)
            if(n.isBlank() || !e.contains("@") || !validBrazilianTaxId(t)){Toast.makeText(this,"Sprawdź dane płatnika i poprawność CPF/CNPJ.",Toast.LENGTH_LONG).show();return@setOnClickListener}
            d.dismiss();createPix(n,e,t)
        }}
        d.show()
    }

    private fun createPix(name:String,email:String,tax:String){
        scope?.launch{try{
            loading("Generowanie PIX…")
            val j=withContext(Dispatchers.IO){api.createPix(mapOf("campaignId" to campaignId,"payerName" to name,"payerEmail" to email,"taxId" to tax)).toBlocking().first()}
            val status=str(j,"status")?.lowercase(Locale.ROOT).orEmpty()
            if(status in setOf("paid","succeeded")){verifyAndFinish();return@launch}
            val code=str(j,"pixCode") ?: throw IllegalStateException(str(j,"message","Message") ?: "Brak kodu PIX.")
            showPixCode(code)
        }catch(e:Exception){error(e.message ?: "Nie udało się utworzyć PIX")}}
    }

    private fun validBrazilianTaxId(value: String): Boolean {
        if (value.length == 11) {
            if (value.all { it == value.first() }) return false
            fun digit(length: Int): Int {
                val sum = (0 until length).sumOf { i -> (value[i] - '0') * (length + 1 - i) }
                val result = (sum * 10) % 11
                return if (result == 10) 0 else result
            }
            return digit(9) == value[9] - '0' && digit(10) == value[10] - '0'
        }
        if (value.length == 14) {
            if (value.all { it == value.first() }) return false
            fun checkDigit(length: Int): Int {
                val weights = if (length == 12) intArrayOf(5,4,3,2,9,8,7,6,5,4,3,2)
                    else intArrayOf(6,5,4,3,2,9,8,7,6,5,4,3,2)
                val sum = (0 until length).sumOf { i -> (value[i] - '0') * weights[i] }
                val remainder = sum % 11
                return if (remainder < 2) 0 else 11 - remainder
            }
            return checkDigit(12) == value[12] - '0' && checkDigit(13) == value[13] - '0'
        }
        return false
    }

    private fun showPixCode(code:String){
        val img=ImageView(this).apply{setImageBitmap(qr(code));layoutParams=LinearLayout.LayoutParams(dp(220),dp(220)).apply{gravity=Gravity.CENTER}}
        val text=TextView(this).apply{text=code;textSize=10f;setTextColor(ink);setTextIsSelectable(true)}
        val box=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(8),dp(16),dp(8));addView(img);addView(text)}
        AlertDialog.Builder(this).setTitle("Zapłać przez PIX").setMessage("Zeskanuj kod w aplikacji bankowej. Status płatności jest sprawdzany automatycznie.")
            .setView(box).setPositiveButton("Kopiuj kod"){_,_->(getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PIX",code))}
            .setNegativeButton("Sprawdź teraz"){_,_->verifyPix()}.setNeutralButton("Anuluj"){_,_->cancelCampaign()}.show()
        startPixPolling()
    }
    private fun qr(code:String):Bitmap{
        val m=QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,600,600)
        val px=IntArray(360000){i->if(m[i%600,i/600])Color.BLACK else Color.WHITE}
        return Bitmap.createBitmap(px,600,600,Bitmap.Config.ARGB_8888)
    }
    private fun startPixPolling(){
        pixPoll?.let(handler::removeCallbacks)
        val task=object:Runnable{override fun run(){verifyPix();handler.postDelayed(this,5000)}}
        pixPoll=task;handler.postDelayed(task,5000)
    }
    private fun verifyPix(){
        if(campaignId.isBlank())return
        scope?.launch{try{
            val response=withContext(Dispatchers.IO){api.verify(campaignId).toBlocking().first()}
            val j=response.body()
            val s=str(j,"status")?.lowercase(Locale.ROOT).orEmpty()
            if(response.isSuccessful && (j==null || bool(j,"paid")==true || s in setOf("paid","succeeded","active","completed"))){pixPoll?.let(handler::removeCallbacks);verifyAndFinish()}
        }catch(_:Exception){}}
    }
    private fun onPaymentSheetResult(result:PaymentSheetResult){
        when(result){is PaymentSheetResult.Completed->verifyAndFinish();is PaymentSheetResult.Canceled->cancelCampaign()
            is PaymentSheetResult.Failed->{cancelCampaign();error(result.error.localizedMessage ?: "Płatność nie powiodła się.")}}
    }
    private fun verifyAndFinish(){
        scope?.launch{try{
            if(campaignId.isNotBlank()) {
                val verified=withContext(Dispatchers.IO){api.verify(campaignId).toBlocking().first()}
                if(!verified.isSuccessful) throw IllegalStateException("Serwer nie potwierdził kampanii (HTTP "+verified.code()+").")
            }
            pixPoll?.let(handler::removeCallbacks)
            Toast.makeText(this@PromotionWizardActivity,"Promocja została potwierdzona.",Toast.LENGTH_LONG).show();finish()
        }catch(e:Exception){error(e.message ?: "Nie udało się potwierdzić promocji.")}}
    }
    private fun cancelCampaign(){
        if(campaignId.isBlank()){finish();return}
        scope?.launch{try{withContext(Dispatchers.IO){api.cancel(campaignId).toBlocking().first()}}catch(_:Exception){};finish()}
    }

    private fun loading(message:String){root.removeAllViews();stickyFooter.removeAllViews();root.addView(label(message,15,true,navy).apply{setPadding(dp(16),dp(28),dp(16),dp(28))})}
    private fun error(message:String){AlertDialog.Builder(this).setTitle(R.string.error_title).setMessage(message).setPositiveButton(android.R.string.ok,null).show();if(root.childCount==0)render()}
    private fun money(amount:Long)=String.format(Locale.getDefault(),"%.2f",amount/Math.pow(10.0,decimals.toDouble()))
    private fun dp(v:Int)=(v*resources.displayMetrics.density+0.5f).toInt()
    private fun label(t:String,size:Int,bold:Boolean,color:Int)=TextView(this).apply{text=t;textSize=size.toFloat();setTextColor(color);if(bold)setTypeface(typeface,Typeface.BOLD);setPadding(0,dp(4),0,dp(4))}
    private fun card(block:LinearLayout.()->Unit)=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(16),dp(16),dp(16));background=GradientDrawable().apply{setColor(Color.WHITE);cornerRadius=dp(18).toFloat();setStroke(dp(1),line)};layoutParams=LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)};block()}
    private fun primary(t:String,enabled:Boolean=true,click:()->Unit)=Button(this).apply{text=t;isAllCaps=false;isEnabled=enabled;setTextColor(Color.WHITE);setTypeface(typeface,Typeface.BOLD);background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(blue,cyan)).apply{cornerRadius=dp(14).toFloat()};alpha=if(enabled)1f else .5f;layoutParams=LinearLayout.LayoutParams(-1,dp(52)).apply{bottomMargin=dp(8)};setOnClickListener{click()}}
    private fun outline(t:String,click:()->Unit)=Button(this).apply{text=t;isAllCaps=false;setTextColor(navy);background=GradientDrawable().apply{setColor(Color.WHITE);cornerRadius=dp(14).toFloat();setStroke(dp(1),line)};layoutParams=LinearLayout.LayoutParams(-1,dp(48)).apply{bottomMargin=dp(8)};setOnClickListener{click()}}
    private fun int(j:JsonObject?,vararg keys:String):Int?=num(j,*keys)?.toInt()
    private fun long(j:JsonObject?,vararg keys:String):Long?=num(j,*keys)?.toLong()
    private fun num(j:JsonObject?,vararg keys:String):Double?{for(k in keys)try{val p=j?.get(k);if(p!=null&&!p.isJsonNull)return p.asDouble}catch(_:Exception){};return null}
    private fun str(j:JsonObject?,vararg keys:String):String?{for(k in keys)try{val p=j?.get(k);if(p!=null&&!p.isJsonNull&&p.asString.isNotBlank())return p.asString}catch(_:Exception){};return null}
    private fun bool(j:JsonObject?,vararg keys:String):Boolean?{for(k in keys)try{val p=j?.get(k);if(p!=null&&!p.isJsonNull)return p.asBoolean}catch(_:Exception){};return null}
}
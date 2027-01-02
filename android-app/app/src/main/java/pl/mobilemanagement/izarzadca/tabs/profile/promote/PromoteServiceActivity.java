package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.gson.JsonObject;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.stripe.android.paymentsheet.PaymentSheet;
import com.stripe.android.paymentsheet.PaymentSheetResult;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.BuildConfig;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.DistanceArea;
import pl.mobilemanagement.izarzadca.common.user.profile.UserProfile;
import pl.mobilemanagement.izarzadca.common.user.profile.UserService;
import pl.mobilemanagement.izarzadca.databinding.ActivityPromoteServiceBinding;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.service.model.ServiceModel;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.api.PromotionApi;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Subscription;

public class PromoteServiceActivity extends AppCompatActivity {

    @Inject UserService userService;
    @Inject PromotionApi promotionApi;
    @Inject ProfileApi profileApi;

    private ActivityPromoteServiceBinding binding;
    private PaymentSheet paymentSheet;
    private GoogleMap promotionMap;
    private int currentStep = 1;
    private Subscription profileSubscription;
    private Subscription distanceAreaSubscription;
    private Subscription policySubscription;
    private Subscription audienceSubscription;
    private Subscription quoteSubscription;
    private Subscription checkoutSubscription;
    private Subscription verifySubscription;
    private final Handler verifyHandler = new Handler(Looper.getMainLooper());
    private CharSequence defaultPayButtonLabel;

    private final List<ServiceModel> services = new ArrayList<>();
    private UserProfile profile;
    private double savedServiceRadiusKm = 10.0;
    private int audienceCount;
    private int minimumRecipients = 10;
    private int maximumRecipients = 10000;
    private int selectedRecipients;
    private long quoteTotalMinor;
    private long minimumTotalMinor;
    private long unitAmountMinor;
    private String quoteCurrency = "";
    private String quotePriceId = "";
    private boolean paymentRequired = true;
    private boolean paymentAvailable = true;
    private boolean promotionEnabled = true;
    private int currencyDecimals = 2;
    private boolean quoteValid;
    private String checkoutKey = UUID.randomUUID().toString();
    private String promotionId;
    private String paymentIntentId;
    private String paymentIntentClientSecret;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.component.inject(this);
        binding = ActivityPromoteServiceBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.promotionMap.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            promotionId = savedInstanceState.getString("promotion_id");
            paymentIntentId = savedInstanceState.getString("promotion_payment_intent");
            checkoutKey = savedInstanceState.getString("promotion_checkout_key", checkoutKey);
        }
        binding.promotionMap.getMapAsync(map -> {
            promotionMap = map;
            updatePromotionMap();
        });

        Toolbar toolbar = binding.toolbar.toolbarWhiteArrow;
        setSupportActionBar(toolbar);
        paymentSheet = new PaymentSheet(this, this::onPaymentSheetResult);

        defaultPayButtonLabel = binding.payNowButton.getText();
        binding.payNowButton.setEnabled(false);
        binding.backButton.setOnClickListener(v -> goToPreviousStep());
        binding.nextButton.setOnClickListener(v -> goToNextStep());
        binding.payNowButton.setOnClickListener(v -> {
            if (paymentIntentId != null && !paymentIntentId.isEmpty()) verifyPromotionPayment(0);
            else startCheckout();
        });
        binding.serviceTypeSpinner.setOnItemClickListener((parent, view, position, id) -> {
            updateWizardButtons();
            updatePaymentSummary();
        });
        binding.sendToUsersSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                selectedRecipients = effectiveMinimumRecipients() + progress;
                binding.sendToUsersValue.setText(String.valueOf(selectedRecipients));
                Rx.safeUnsubscribe(quoteSubscription);
                quoteTotalMinor = 0L;
                quoteValid = false;
                binding.totalPriceText.setText(getString(R.string.promotion_quote_pending));
                updatePayButton();
                updateWizardButtons();
                updatePaymentSummary();
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                refreshQuote();
            }
        });

        updateWizardStep();
        loadProfile();
        loadPromotionRules();
    }

    private void loadProfile() {
        Rx.safeUnsubscribe(profileSubscription, distanceAreaSubscription, audienceSubscription, quoteSubscription);
        // Use the current server profile and resolve its saved service-area ID
        // against the same distance-area dictionary used by the Profile editor.
        profileSubscription = userService.getProfileFromApi()
                .compose(Rx.applySchedulers())
                .subscribe(user -> {
                    profile = user;
                    services.clear();
                    if (user.providedServices != null) services.addAll(user.providedServices);
                    List<String> names = new ArrayList<>();
                    for (ServiceModel service : services) names.add(service.name);
                    binding.serviceTypeSpinner.setAdapter(new ArrayAdapter<>(this,
                            android.R.layout.simple_list_item_1, names));
                    if (services.isEmpty()) {
                        showMessage(getString(R.string.choose_service_type));
                        updatePayButton();
                        updateWizardStep();
                        return;
                    }
                    binding.serviceTypeSpinner.setText(names.get(0), false);
                    updateWizardButtons();
                    resolveSavedServiceArea(user);
                }, error -> {
                    showMessage(getString(R.string.promotion_error_generic));
                    updatePayButton();
                });
    }

    private void resolveSavedServiceArea(UserProfile user) {
        Rx.safeUnsubscribe(distanceAreaSubscription);
        distanceAreaSubscription = profileApi.getDistanceArea()
                .compose(Rx.applySchedulers())
                .subscribe(areas -> {
                    DistanceArea selected = null;
                    if (areas != null) {
                        for (DistanceArea area : areas) {
                            if (area != null && area.id == user.companyBusinessAreaId) {
                                selected = area;
                                break;
                            }
                        }
                    }
                    if (selected != null) {
                        double parsed = parsePromotionRadiusKm(selected.value);
                        if (parsed > 0) {
                            savedServiceRadiusKm = parsed;
                            binding.companyAreaSpinner.setText(selected.value, false);
                        }
                    } else {
                        applyProfileAreaFallback(user);
                    }
                    updatePromotionMap();
                    loadAudience();
                }, error -> {
                    applyProfileAreaFallback(user);
                    loadAudience();
                });
    }

    private void applyProfileAreaFallback(UserProfile user) {
        double parsed = parsePromotionRadiusKm(user.companyBusinessArea);
        if (parsed > 0) savedServiceRadiusKm = parsed;
        if (user.companyBusinessArea != null) {
            binding.companyAreaSpinner.setText(user.companyBusinessArea, false);
        }
        updatePromotionMap();
    }

    private void loadPromotionRules() {
        paymentAvailable = false;
        policySubscription = promotionApi.getPromotionPolicy()
                .compose(Rx.applySchedulers())
                .subscribe(policy -> {
                    minimumRecipients = Math.max(10, intValue(policy, "minRecipients", "10"));
                    maximumRecipients = Math.max(minimumRecipients,
                            intValue(policy, "maxRecipients", "10000"));
                    minimumTotalMinor = longValue(policy, "minimumTotalAmountMinor",
                            "minimumTotalAmountMinor", "minimumTotal", "0");
                    unitAmountMinor = longValue(policy, "unitAmountMinor", "unitAmountMinor",
                            "pricePerRecipientMinor", "0");
                    quoteCurrency = stringValue(policy, "currency");
                    if (quoteCurrency == null) quoteCurrency = "";
                    quoteCurrency = quoteCurrency.toLowerCase(Locale.ROOT);
                    currencyDecimals = Math.max(0, Math.min(3,
                            intValue(policy, "currencyDecimals", "2")));
                    paymentRequired = boolValue(policy, "paymentRequired", true);
                    promotionEnabled = boolValue(policy, "enabled", true);
                    paymentAvailable = promotionEnabled && boolValue(policy, "paymentAvailable", true);
                    refreshRecipientOptions();
                    refreshQuote();
                    updateWizardButtons();
                }, error -> {
                    // If the policy lookup is temporarily unavailable, retain
                    // documented API defaults. The separate promotion-quote call
                    // still resolves country-specific price and minimum recipients.
                    minimumRecipients = 10;
                    maximumRecipients = 10000;
                    minimumTotalMinor = 0L;
                    unitAmountMinor = 0L;
                    paymentRequired = true;
                    promotionEnabled = true;
                    paymentAvailable = true;
                    quoteCurrency = ""; // Do not assume Brazil/PIX when policy lookup fails.
                    refreshRecipientOptions();
                    refreshQuote();
                });
    }

    private void loadAudience() {
        Rx.safeUnsubscribe(audienceSubscription, quoteSubscription);
        audienceCount = 0;
        quoteValid = false;
        binding.countOfPotentialCustomers.setText("…");
        updateWizardButtons();
        audienceSubscription = promotionApi.getPromotionAudience(promotionRadiusKm())
                .compose(Rx.applySchedulers())
                .subscribe(audience -> {
                    audienceCount = Math.max(0, intValue(audience,
                            "recipientCount", "eligibleCustomers", "eligibleCount",
                            "potentialCustomers", "potentialCustomerCount",
                            "customerCount", "count", "total", "recipients", "0"));
                    binding.countOfPotentialCustomers.setText(String.valueOf(audienceCount));
                    selectedRecipients = Math.min(audienceCount,
                            Math.max(effectiveMinimumRecipients(), selectedRecipients));
                    refreshRecipientOptions();
                    refreshQuote();
                    updateWizardButtons();
                    updatePaymentSummary();
                }, error -> {
                    audienceCount = 0;
                    binding.countOfPotentialCustomers.setText("0");
                    quoteValid = false;
                    updatePayButton();
                    updateWizardButtons();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void refreshRecipientOptions() {
        int minimum = effectiveMinimumRecipients();
        int upper = Math.min(audienceCount, maximumRecipients);
        if (upper < minimum) {
            selectedRecipients = Math.max(0, upper);
            binding.sendToUsersSlider.setMax(0);
            binding.sendToUsersSlider.setProgress(0);
            binding.sendToUsersSlider.setEnabled(false);
            binding.sendToUsersValue.setText(String.valueOf(selectedRecipients));
            binding.recipientRangeText.setText("");
        } else {
            selectedRecipients = Math.max(minimum, Math.min(upper, selectedRecipients));
            binding.sendToUsersSlider.setMax(upper - minimum);
            binding.sendToUsersSlider.setProgress(selectedRecipients - minimum);
            binding.sendToUsersSlider.setEnabled(true);
            binding.sendToUsersValue.setText(String.valueOf(selectedRecipients));
            binding.recipientRangeText.setText(minimum + " – " + upper);
        }
        if (minimum > 10) {
            binding.minRecipientsInfo.setVisibility(View.VISIBLE);
            binding.minRecipientsInfo.setText(getString(R.string.promotion_min_recipients_info, minimum));
        } else {
            binding.minRecipientsInfo.setVisibility(View.GONE);
        }
        updatePayButton();
        updateWizardButtons();
    }

    private int effectiveMinimumRecipients() {
        int minimum = Math.max(10, minimumRecipients);
        if (paymentRequired && minimumTotalMinor > 0 && unitAmountMinor > 0) {
            minimum = Math.max(minimum, (int) Math.ceil((double) minimumTotalMinor / unitAmountMinor));
        }
        return minimum;
    }

    private void refreshQuote() {
        int minimum = effectiveMinimumRecipients();
        quoteValid = paymentAvailable && !services.isEmpty()
                && audienceCount >= minimum
                && selectedRecipients >= minimum
                && selectedRecipients <= audienceCount;
        if (!quoteValid) {
            quoteTotalMinor = 0L;
            if (!paymentAvailable) {
                binding.totalPriceText.setText(getString(R.string.promotion_error_generic));
            } else if (!paymentRequired) {
                binding.totalPriceText.setText(getString(R.string.promotion_free));
            } else {
                binding.totalPriceText.setText(getString(R.string.promotion_quote_pending));
            }
            updatePayButton();
            updateWizardButtons();
            updatePaymentSummary();
            return;
        }

        // Do not advance using a stale quote while the server recalculates.
        quoteValid = false;
        updateWizardButtons();
        JsonObject request = new JsonObject();
        request.addProperty("recipientCount", selectedRecipients);
        Rx.safeUnsubscribe(quoteSubscription);
        quoteSubscription = promotionApi.getPromotionQuote(request)
                .compose(Rx.applySchedulers())
                .subscribe(quote -> {
                    paymentAvailable = promotionEnabled && boolValue(quote, "paymentAvailable", true);
                    paymentRequired = boolValue(quote, "paymentRequired", true);
                    minimumRecipients = Math.max(10, intValue(quote, "minRecipients", "10"));
                    unitAmountMinor = longValue(quote, "unitAmountMinor", "unitAmountMinor", "0");
                    minimumTotalMinor = longValue(quote, "minimumTotalAmountMinor",
                            "minimumTotalAmountMinor", "0");
                    currencyDecimals = Math.max(0, Math.min(3,
                            intValue(quote, "currencyDecimals", "2")));
                    String currency = stringValue(quote, "currency");
                    if (currency != null && !currency.isEmpty()) {
                        quoteCurrency = currency.toLowerCase(Locale.ROOT);
                    }

                    int required = effectiveMinimumRecipients();
                    if (selectedRecipients < required && audienceCount >= required) {
                        selectedRecipients = required;
                        refreshRecipientOptions();
                        refreshQuote();
                        return;
                    }

                    quotePriceId = stringValue(quote, "priceId");
                    quoteTotalMinor = longValue(quote, "totalAmountMinor", "totalAmountMinor", "0");
                    quoteValid = paymentAvailable && !services.isEmpty()
                            && audienceCount >= required
                            && selectedRecipients >= required
                            && selectedRecipients <= audienceCount;
                    if (!paymentAvailable) {
                        binding.totalPriceText.setText(getString(R.string.promotion_error_generic));
                    } else if (!paymentRequired) {
                        binding.totalPriceText.setText(getString(R.string.promotion_free));
                    } else if (quoteTotalMinor > 0) {
                        binding.totalPriceText.setText(formatAmount(quoteTotalMinor, quoteCurrency));
                    } else {
                        binding.totalPriceText.setText(getString(R.string.promotion_quote_pending));
                    }
                    updatePayButton();
                    updateWizardButtons();
                    updatePaymentSummary();
                }, error -> {
                    // The checkout endpoint remains authoritative if quote preview is unavailable.
                    quoteTotalMinor = 0L;
                    quoteValid = paymentAvailable && !services.isEmpty()
                            && audienceCount >= minimum
                            && selectedRecipients >= minimum
                            && selectedRecipients <= audienceCount;
                    binding.totalPriceText.setText(getString(R.string.promotion_quote_pending));
                    updatePayButton();
                    updateWizardButtons();
                    updatePaymentSummary();
                });
    }

    private void startCheckout() {
        if (!paymentAvailable || services.isEmpty() || selectedRecipients < effectiveMinimumRecipients()
                || selectedRecipients > audienceCount) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        ServiceModel selected = null;
        String selectedName = binding.serviceTypeSpinner.getText().toString();
        for (ServiceModel service : services) {
            if (service.name.equals(selectedName)) selected = service;
        }
        if (selected == null || selected.serviceId == null || selected.serviceId.isEmpty()) {
            showMessage(getString(R.string.choose_service_type));
            return;
        }
        String message = profile == null || profile.companyDescription == null
                ? "" : profile.companyDescription.trim();

        // Exact .NET 10 request DTO: ServiceTypeId, RadiusKm, MaxRecipients, Message.
        JsonObject request = new JsonObject();
        request.addProperty("serviceTypeId", selected.serviceId);
        request.addProperty("radiusKm", promotionRadiusKm());
        request.addProperty("maxRecipients", selectedRecipients);
        request.addProperty("message", message);
        request.addProperty("idempotencyKey", checkoutKey);
        request.addProperty("expectedTotalAmountMinor", quoteTotalMinor);
        request.addProperty("expectedCurrency", quoteCurrency);
        if (quotePriceId != null && !quotePriceId.isEmpty()) request.addProperty("expectedPriceId", quotePriceId);

        binding.payNowButton.setEnabled(false);
        checkoutSubscription = promotionApi.createPromotionPaymentIntent(request)
                .compose(Rx.applySchedulers())
                .subscribe(this::handleCheckout, error -> {
                    updatePayButton();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void handleCheckout(JsonObject root) {
        // The API returns two distinct IDs: promotionId is the campaign
        // correlation ID; paymentIntentId/id is the Stripe PaymentIntent.
        promotionId = stringValue(root, "promotionId");
        paymentIntentId = stringValue(root, "paymentIntentId", "id");
        paymentIntentClientSecret = stringValue(root, "clientSecret", "paymentIntentClientSecret");
        if (promotionId == null || promotionId.isEmpty()
                || paymentIntentId == null || paymentIntentId.isEmpty()) {
            clearPendingPayment();
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }

        String currency = stringValue(root, "currency");
        if (currency != null && !currency.isEmpty()) quoteCurrency = currency.toLowerCase(Locale.ROOT);
        long amount = longValue(root, "totalAmountMinor", "amountMinor", "amount", "0");
        if (amount > 0) {
            quoteTotalMinor = amount;
            binding.totalPriceText.setText(formatAmount(amount, quoteCurrency));
        }
        paymentRequired = boolValue(root, "paymentRequired", true);
        updatePayButton();
        if (!paymentRequired) {
            verifyPromotionPayment(0);
            return;
        }

        // The deployed .NET 10 API creates a Stripe PaymentIntent for promotion.
        // It does not expose a PIX promotion endpoint, so use the supported
        // PaymentSheet flow for every country/currency, including BRL.
        presentCardPayment(root);
    }

    private void presentCardPayment(JsonObject json) {
        if (paymentIntentClientSecret == null || paymentIntentClientSecret.isEmpty()) {
            clearPendingPayment();
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        String publishableKey = stringValue(json, "publishableKey");
        if (publishableKey == null || !(publishableKey.trim().startsWith("pk_live_") || publishableKey.trim().startsWith("pk_test_"))) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        com.stripe.android.PaymentConfiguration.init(getApplicationContext(), publishableKey.trim());
        PaymentSheet.Configuration.Builder config = new PaymentSheet.Configuration.Builder("ServiceApp")
                .allowsDelayedPaymentMethods(true);
        JsonObject customer = json.has("customer") && json.get("customer").isJsonObject()
                ? json.getAsJsonObject("customer") : new JsonObject();
        String customerId = stringValue(customer, "id");
        String ephemeralKey = stringValue(customer, "ephemeralKeySecret");
        if (customerId == null || customerId.isEmpty()) customerId = stringValue(json, "customerId");
        if (ephemeralKey == null || ephemeralKey.isEmpty()) ephemeralKey = stringValue(json, "ephemeralKeySecret", "ephemeralKey");
        if (customerId != null && !customerId.isEmpty() && ephemeralKey != null && !ephemeralKey.isEmpty()) {
            config.customer(new PaymentSheet.CustomerConfiguration(customerId, ephemeralKey));
        }
        paymentSheet.presentWithPaymentIntent(paymentIntentClientSecret, config.build());
    }

    private void onPaymentSheetResult(PaymentSheetResult result) {
        if (result instanceof PaymentSheetResult.Completed) verifyPromotionPayment(0);
        else cancelPendingPayment();
    }

    private void cancelPendingPayment() {
        if (promotionId == null || paymentIntentId == null) return;
        JsonObject request = new JsonObject();
        request.addProperty("promotionId", promotionId);
        request.addProperty("paymentIntentId", paymentIntentId);
        binding.payNowButton.setEnabled(false);
        verifySubscription = promotionApi.cancelPromotionPayment(request).compose(Rx.applySchedulers())
                .subscribe(result -> {
                    if (boolValue(result, "canceled", false)) clearPendingPayment();
                    else verifyPromotionPayment(0);
                }, error -> verifyPromotionPayment(0));
    }

    private void verifyPromotionPayment(int attempt) {
        if (promotionId == null || promotionId.isEmpty()
                || paymentIntentId == null || paymentIntentId.isEmpty()) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        binding.payNowButton.setEnabled(false);
        JsonObject request = new JsonObject();
        request.addProperty("promotionId", promotionId);
        request.addProperty("paymentIntentId", paymentIntentId);
        verifySubscription = promotionApi.verifyPromotionPayment(request)
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    boolean paid = boolValue(result, "paid", false);
                    String status = stringValue(result, "status");
                    if (paid && "sent".equalsIgnoreCase(status)) {
                        int sent = intValue(result, "notificationsSent", "0");
                        showMessage(sent > 0
                                ? getString(R.string.promotion_payment_sent, sent)
                                : getString(R.string.promotion_payment_dispatched));
                        clearPendingPayment();
                        finish();
                    } else if (attempt < 5) {
                        verifyHandler.postDelayed(() -> verifyPromotionPayment(attempt + 1), 3000L);
                    } else {
                        showMessage(getString(R.string.promotion_payment_pending));
                        // Keep the PaymentIntent IDs so the provider cannot accidentally
                        // create a second charge while confirmation is unresolved.
                        updatePayButton();
                    }
                }, error -> {
                    if (attempt < 5) {
                        verifyHandler.postDelayed(() -> verifyPromotionPayment(attempt + 1), 3000L);
                    } else {
                        showMessage(getString(R.string.promotion_payment_verification_delayed));
                        updatePayButton();
                    }
                });
    }

    private void clearPendingPayment() {
        verifyHandler.removeCallbacksAndMessages(null);
        promotionId = null;
        paymentIntentId = null;
        paymentIntentClientSecret = null;
        checkoutKey = UUID.randomUUID().toString();
        updatePayButton();
    }

    private double promotionRadiusKm() {
        return savedServiceRadiusKm;
    }

    // Coverage areas are stored as localized labels (for example "10 000 km").
    // Do not silently turn large configured areas into the 10 km default.
    static double parsePromotionRadiusKm(String area) {
        if (area == null || area.trim().isEmpty()) return 10.0;

        String numeric = area.trim()
                .replaceAll("(?i)km", "")
                .replaceAll("\\s+", "");
        int comma = numeric.lastIndexOf(',');
        int dot = numeric.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // The last separator is the decimal separator; earlier ones group thousands.
            char decimal = comma > dot ? ',' : '.';
            numeric = numeric.replace(decimal == ',' ? "." : ",", "");
            if (decimal == ',') numeric = numeric.replace(',', '.');
        } else if (comma >= 0) {
            if (numeric.matches(".*,[0-9]{3}$") || numeric.matches(".*,[0-9]{3},[0-9]{3}$")) {
                numeric = numeric.replace(",", "");
            } else {
                numeric = numeric.replace(',', '.');
            }
        } else if (dot >= 0 && numeric.matches(".*\\.[0-9]{3}$")) {
            numeric = numeric.replace(".", "");
        }

        try {
            double value = Double.parseDouble(numeric);
            // Match the deployed API's supported range: 1 to 20,015.1 km.
            if (Double.isFinite(value) && value > 0 && value <= 20015.1) return Math.max(1.0, value);
        } catch (NumberFormatException ignored) { }
        return 10.0;
    }

    private void updatePayButton() {
        boolean unresolvedPayment = paymentIntentId != null && !paymentIntentId.isEmpty();
        if (unresolvedPayment) {
            binding.payNowButton.setText(getString(R.string.promotion_verify_payment));
            binding.payNowButton.setEnabled(true);
            updateWizardButtons();
            return;
        }
        if (defaultPayButtonLabel != null) binding.payNowButton.setText(defaultPayButtonLabel);
        binding.payNowButton.setEnabled(quoteValid && audienceCount >= minimumRecipients
                && selectedRecipients >= minimumRecipients && selectedRecipients <= audienceCount
                && !services.isEmpty());
        updateWizardButtons();
    }

    private void updateWizardStep() {
        binding.step1Container.setVisibility(currentStep == 1 ? View.VISIBLE : View.GONE);
        binding.step2Container.setVisibility(currentStep == 2 ? View.VISIBLE : View.GONE);
        binding.step3Container.setVisibility(currentStep == 3 ? View.VISIBLE : View.GONE);
        binding.step4Container.setVisibility(currentStep == 4 ? View.VISIBLE : View.GONE);
        binding.stepCaption.setText(currentStep + "/4");
        binding.stepProgress.setProgress(currentStep * 25);
        String title;
        switch (currentStep) {
            case 1: title = getString(R.string.choose_service_type); break;
            case 2: title = getString(R.string.potential_customers_text); break;
            case 3: title = getString(R.string.send_to_users_text); break;
            default: title = getString(R.string.payment_message_title_ok); break;
        }
        binding.stepTitle.setText(title);
        if (getSupportActionBar() != null) getSupportActionBar().setTitle(getString(R.string.promote_my_service));
        binding.priceFooter.setVisibility(currentStep >= 3 ? View.VISIBLE : View.GONE);
        updateWizardButtons();
        updatePayButton();
        if (currentStep == 4) updatePaymentSummary();
    }

    private void updateWizardButtons() {
        if (binding == null) return;
        binding.backButton.setVisibility(currentStep > 1 ? View.VISIBLE : View.GONE);
        boolean paymentPending = paymentIntentId != null && !paymentIntentId.isEmpty();
        binding.backButton.setEnabled(!paymentPending);
        binding.backButton.setAlpha(paymentPending ? 0.5f : 1f);
        binding.nextButton.setVisibility(currentStep < 4 ? View.VISIBLE : View.GONE);
        binding.payNowButton.setVisibility(currentStep == 4 ? View.VISIBLE : View.GONE);
        boolean canAdvance;
        if (currentStep == 1) {
            canAdvance = !services.isEmpty();
        } else if (currentStep == 2) {
            canAdvance = profile != null && audienceCount >= effectiveMinimumRecipients();
        } else if (currentStep == 3) {
            canAdvance = quoteValid;
        } else {
            canAdvance = false;
        }
        binding.nextButton.setEnabled(canAdvance);
        binding.nextButton.setAlpha(canAdvance ? 1f : 0.5f);
    }

    private void goToNextStep() {
        if (currentStep == 1) {
            if (services.isEmpty()) {
                showMessage(getString(R.string.choose_service_type));
                return;
            }
            currentStep = 2;
        } else if (currentStep == 2) {
            if (audienceCount < effectiveMinimumRecipients()) {
                showMessage(getString(R.string.promotion_error_generic));
                return;
            }
            currentStep = 3;
            refreshQuote();
        } else if (currentStep == 3) {
            if (!quoteValid) {
                showMessage(getString(R.string.promotion_error_generic));
                return;
            }
            currentStep = 4;
            updatePaymentSummary();
        }
        updateWizardStep();
    }

    private void goToPreviousStep() {
        if (paymentIntentId != null && !paymentIntentId.isEmpty()) {
            showMessage(getString(R.string.promotion_payment_pending));
            return;
        }
        if (currentStep <= 1) {
            finish();
            return;
        }
        currentStep--;
        updateWizardStep();
    }

    private void updatePaymentSummary() {
        if (binding == null) return;
        String serviceName = binding.serviceTypeSpinner.getText() == null
                ? "" : binding.serviceTypeSpinner.getText().toString();
        String areaName = binding.companyAreaSpinner.getText() == null
                ? "" : binding.companyAreaSpinner.getText().toString();
        String summary = getString(R.string.summary_order) + ": " + serviceName
                + "\n" + getString(R.string.registration_company_data_range) + ": " + areaName
                + "\n" + getString(R.string.potential_customers_text) + ": " + audienceCount
                + "\n" + getString(R.string.send_to_users_text) + ": " + selectedRecipients;
        binding.paymentSummaryText.setText(summary);
    }

    private void updatePromotionMap() {
        if (binding == null) return;
        boolean hasCoordinates = profile != null
                && (Math.abs(profile.lat) > 0.000001 || Math.abs(profile.lng) > 0.000001);
        binding.promotionMap.setVisibility(hasCoordinates ? View.VISIBLE : View.GONE);
        binding.mapUnavailableText.setVisibility(hasCoordinates ? View.GONE : View.VISIBLE);
        if (!hasCoordinates || promotionMap == null) return;

        LatLng center = new LatLng(profile.lat, profile.lng);
        promotionMap.clear();
        promotionMap.getUiSettings().setZoomControlsEnabled(true);
        promotionMap.addMarker(new MarkerOptions().position(center)
                .title(getString(R.string.registration_company_data_range)));
        promotionMap.addCircle(new CircleOptions()
                .center(center)
                .radius(savedServiceRadiusKm * 1000.0)
                .strokeColor(Color.rgb(22, 65, 148))
                .strokeWidth(2.5f)
                .fillColor(Color.argb(38, 22, 65, 148)));
        double zoom = 12.0 - (Math.log(Math.max(1.0, savedServiceRadiusKm)) / Math.log(2.0));
        float cameraZoom = (float) Math.max(1.0, Math.min(15.0, zoom));
        promotionMap.moveCamera(CameraUpdateFactory.newLatLngZoom(center, cameraZoom));
    }

    private String formatAmount(long minor, String currency) {
        try {
            NumberFormat format = NumberFormat.getCurrencyInstance();
            format.setCurrency(java.util.Currency.getInstance(currency.toUpperCase(Locale.ROOT)));
            return format.format(minor / Math.pow(10.0, currencyDecimals));
        } catch (Exception ignored) {
            return String.format(Locale.getDefault(), "%." + currencyDecimals + "f %s", minor / Math.pow(10.0, currencyDecimals), currency.toUpperCase(Locale.ROOT));
        }
    }

    private int intValue(JsonObject json, String... keysAndFallback) {
        if (keysAndFallback == null || keysAndFallback.length == 0) return 0;
        String fallback = keysAndFallback[keysAndFallback.length - 1];
        for (int i = 0; i < keysAndFallback.length - 1; i++) {
            String key = keysAndFallback[i];
            if (key == null || key.isEmpty() || !json.has(key) || json.get(key).isJsonNull()) continue;
            try {
                long value = json.get(key).getAsLong();
                return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
            } catch (Exception ignored) { }
        }
        try {
            long value = Long.parseLong(fallback);
            return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
        } catch (Exception ignored) { return 0; }
    }

    private long longValue(JsonObject json, String k1, String k2, String fallback) {
        return longValue(json, k1, "", "", fallback);
    }

    private long longValue(JsonObject json, String k1, String k2, String k3, String fallback) {
        for (String key : new String[]{k1, k2, k3}) {
            if (key == null || key.isEmpty() || !json.has(key) || json.get(key).isJsonNull()) continue;
            try { return json.get(key).getAsLong(); } catch (Exception ignored) { }
        }
        try { return Long.parseLong(fallback); } catch (Exception ignored) { return 0L; }
    }

    private String stringValue(JsonObject json, String... keys) {
        for (String key : keys) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
                try { return json.get(key).getAsString(); } catch (Exception ignored) { }
            }
        }
        return "";
    }

    private boolean boolValue(JsonObject json, String key, boolean fallback) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsBoolean() : fallback;
    }

    private void showMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        binding.promotionMap.onStart();
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.promotionMap.onResume();
    }

    @Override
    protected void onPause() {
        binding.promotionMap.onPause();
        super.onPause();
    }

    @Override
    protected void onStop() {
        binding.promotionMap.onStop();
        super.onStop();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        binding.promotionMap.onLowMemory();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        binding.promotionMap.onSaveInstanceState(outState);
        outState.putString("promotion_id", promotionId);
        outState.putString("promotion_payment_intent", paymentIntentId);
        outState.putString("promotion_checkout_key", checkoutKey);
    }

    @Override
    protected void onDestroy() {
        binding.promotionMap.onDestroy();
        Rx.safeUnsubscribe(profileSubscription, distanceAreaSubscription, policySubscription, audienceSubscription,
                quoteSubscription, checkoutSubscription, verifySubscription);
        verifyHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    public static void start(Context context) {
        context.startActivity(new Intent(context, PromoteServiceActivity.class));
    }

    @Override
    public void onBackPressed() {
        goToPreviousStep();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            goToPreviousStep();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}


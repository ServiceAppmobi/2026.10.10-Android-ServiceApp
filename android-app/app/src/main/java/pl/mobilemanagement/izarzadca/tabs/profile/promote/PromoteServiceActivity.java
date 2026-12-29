package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.gson.JsonObject;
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
    private Subscription profileSubscription;
    private Subscription distanceAreaSubscription;
    private Subscription policySubscription;
    private Subscription audienceSubscription;
    private Subscription quoteSubscription;
    private Subscription checkoutSubscription;
    private Subscription verifySubscription;
    private Subscription cancelSubscription;
    private final Handler verifyHandler = new Handler(Looper.getMainLooper());

    private final List<ServiceModel> services = new ArrayList<>();
    private UserProfile profile;
    private double savedServiceRadiusKm = 10.0;
    private int audienceCount;
    private int minimumRecipients = 10;
    private int maximumRecipients = 1000;
    private int selectedRecipients;
    private long quoteTotalMinor;
    private long minimumTotalMinor;
    private long unitAmountMinor;
    private String quoteCurrency = "";
    private String quotePriceId = "";
    private boolean paymentRequired = true;
    private boolean paymentAvailable = true;
    private int currencyDecimals = 2;
    private boolean quoteValid;
    private String checkoutKey = UUID.randomUUID().toString();
    private String campaignId;
    private String paymentIntentClientSecret;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.component.inject(this);
        binding = ActivityPromoteServiceBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        Toolbar toolbar = binding.toolbar.toolbarWhiteArrow;
        setSupportActionBar(toolbar);
        paymentSheet = new PaymentSheet(this, this::onPaymentSheetResult);

        binding.payNowButton.setEnabled(false);
        binding.payNowButton.setOnClickListener(v -> startCheckout());
        binding.serviceTypeSpinner.setOnItemClickListener((parent, view, position, id) -> refreshQuote());
        binding.sendToUsersSpinner.setOnItemClickListener((parent, view, position, id) -> {
            String selected = String.valueOf(parent.getItemAtPosition(position));
            try {
                selectedRecipients = Integer.parseInt(selected);
                refreshQuote();
            } catch (NumberFormatException ignored) {
                showMessage(getString(R.string.promotion_error_generic));
            }
        });

        loadProfile();
        loadPromotionRules();
    }

    private void loadProfile() {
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
                        return;
                    }
                    binding.serviceTypeSpinner.setText(names.get(0), false);
                    resolveSavedServiceArea(user);
                }, error -> {
                    showMessage(getString(R.string.promotion_error_generic));
                    updatePayButton();
                });
    }

    private void resolveSavedServiceArea(UserProfile user) {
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
    }

    private void loadPromotionRules() {
        paymentAvailable = false;
        policySubscription = promotionApi.getPromotionPolicy()
                .compose(Rx.applySchedulers())
                .subscribe(policy -> {
                    minimumRecipients = Math.max(10, intValue(policy, "minRecipients", "10"));
                    maximumRecipients = Math.max(minimumRecipients,
                            intValue(policy, "maxRecipients", "1000"));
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
                    paymentAvailable = boolValue(policy, "paymentAvailable", true);
                    refreshRecipientOptions();
                    refreshQuote();
                }, error -> {
                    // The deployed shared WebService does not expose a separate
                    // promotion-policy endpoint. Match iOS: use the documented
                    // 10-recipient minimum and let create-promotion-payment-intent
                    // calculate the authoritative amount on the server.
                    minimumRecipients = 10;
                    maximumRecipients = 1000;
                    minimumTotalMinor = 0L;
                    unitAmountMinor = 0L;
                    paymentRequired = true;
                    paymentAvailable = true;
                    quoteCurrency = ""; // Do not assume Brazil/PIX when policy lookup fails.
                    refreshRecipientOptions();
                    refreshQuote();
                });
    }

    private void loadAudience() {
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
                }, error -> {
                    audienceCount = 0;
                    binding.countOfPotentialCustomers.setText("0");
                    quoteValid = false;
                    updatePayButton();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void refreshRecipientOptions() {
        List<String> options = new ArrayList<>();
        int upper = Math.min(audienceCount, maximumRecipients);
        int start = effectiveMinimumRecipients();
        if (upper >= start) {
            options.add(String.valueOf(start));
            for (int n = start + 10; n < upper; n += 10) options.add(String.valueOf(n));
            if (upper > start && !options.contains(String.valueOf(upper))) options.add(String.valueOf(upper));
        }
        binding.sendToUsersSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, options));
        if (selectedRecipients > 0 && upper >= selectedRecipients) {
            binding.sendToUsersSpinner.setText(String.valueOf(selectedRecipients), false);
        } else if (!options.isEmpty()) {
            selectedRecipients = Integer.parseInt(options.get(0));
            binding.sendToUsersSpinner.setText(options.get(0), false);
        }
        updatePayButton();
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
        quoteTotalMinor = unitAmountMinor > 0
                ? unitAmountMinor * (long) selectedRecipients : 0L;
        if (!paymentAvailable) {
            binding.totalPriceText.setText(getString(R.string.promotion_error_generic));
        } else if (!paymentRequired) {
            binding.totalPriceText.setText("Gratis");
        } else if (quoteTotalMinor > 0) {
            binding.totalPriceText.setText(formatAmount(quoteTotalMinor, quoteCurrency));
        } else {
            binding.totalPriceText.setText("Kwota zostanie potwierdzona przez serwer");
        }
        updatePayButton();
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

        binding.payNowButton.setEnabled(false);
        checkoutSubscription = promotionApi.createPromotionPaymentIntent(request)
                .compose(Rx.applySchedulers())
                .subscribe(this::handleCheckout, error -> {
                    updatePayButton();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void handleCheckout(JsonObject root) {
        campaignId = stringValue(root, "campaignId", "id");
        paymentIntentClientSecret = stringValue(root, "clientSecret", "paymentIntentClientSecret");
        if (campaignId == null || campaignId.isEmpty()) {
            updatePayButton();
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
        if (!paymentRequired) {
            verifyPromotionPayment(0);
            return;
        }

        // Brazil supports both one-time PIX and Stripe card checkout for
        // promotion campaigns. Other currencies continue through Stripe.
        if ("brl".equalsIgnoreCase(quoteCurrency)) {
            showPixOrCardChoice(root);
        } else {
            presentCardPayment(root);
        }
    }

    private void showPixOrCardChoice(JsonObject checkout) {
        String amountText = quoteTotalMinor > 0 ? formatAmount(quoteTotalMinor, quoteCurrency) : "";
        String message = amountText.isEmpty()
                ? "Escolha como pagar a promoção."
                : amountText + "\\nEscolha como pagar a promoção.";
        new AlertDialog.Builder(this)
                .setTitle("Pagamento da promoção")
                .setMessage(message)
                .setPositiveButton("PIX", (dialog, which) ->
                        PromotionPixActivity.startForResult(this, campaignId))
                .setNeutralButton("Cartão", (dialog, which) -> presentCardPayment(checkout))
                .setNegativeButton("Cancelar", (dialog, which) -> cancelPromotionPayment())
                .setOnCancelListener(dialog -> cancelPromotionPayment())
                .show();
    }

    private void presentCardPayment(JsonObject json) {
        if (paymentIntentClientSecret == null || paymentIntentClientSecret.isEmpty()) {
            updatePayButton();
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        String publishableKey = stringValue(json, "publishableKey");
        if (publishableKey == null || publishableKey.isEmpty()) publishableKey = BuildConfig.STRIPE_PUBLISHABLE_KEY;
        if (publishableKey == null || publishableKey.isEmpty()) {
            showMessage(getString(R.string.promotion_error_generic));
            updatePayButton();
            return;
        }
        com.stripe.android.PaymentConfiguration.init(getApplicationContext(), publishableKey);
        PaymentSheet.Configuration.Builder config = new PaymentSheet.Configuration.Builder("ServiceApp")
                .allowsDelayedPaymentMethods(false);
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PromotionPixActivity.REQUEST_CODE) return;
        if (resultCode == Activity.RESULT_OK) {
            finish();
        } else {
            // PIX activity cancels its pending campaign on explicit cancellation.
            campaignId = null;
            paymentIntentClientSecret = null;
            updatePayButton();
        }
    }

    private void onPaymentSheetResult(PaymentSheetResult result) {
        if (result instanceof PaymentSheetResult.Completed) {
            verifyPromotionPayment(0);
        } else if (result instanceof PaymentSheetResult.Failed) {
            showMessage(getString(R.string.promotion_error_generic));
            cancelPromotionPayment();
        } else {
            cancelPromotionPayment();
            updatePayButton();
        }
    }

    private void verifyPromotionPayment(int attempt) {
        if (campaignId == null || campaignId.isEmpty()) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        verifySubscription = promotionApi.verifyPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    boolean paid = boolValue(result, "paid", false);
                    String status = stringValue(result, "status");
                    if (paid || "paid".equalsIgnoreCase(status)) {
                        int sent = intValue(result, "notificationsSent", "0");
                        showMessage(sent > 0
                                ? "Płatność potwierdzona. Promocja wysłana do " + sent + " odbiorców."
                                : "Płatność potwierdzona. Promocja została przekazana do wysyłki.");
                        finish();
                    } else if (attempt < 5) {
                        verifyHandler.postDelayed(() -> verifyPromotionPayment(attempt + 1), 3000L);
                    } else {
                        showMessage("Płatność nie została jeszcze potwierdzona. Nie płać ponownie; spróbuj ponownie za chwilę.");
                        updatePayButton();
                    }
                }, error -> {
                    if (attempt < 5) {
                        verifyHandler.postDelayed(() -> verifyPromotionPayment(attempt + 1), 3000L);
                    } else {
                        showMessage("Płatność może być w toku. Nie płać ponownie; ponów weryfikację za chwilę.");
                        updatePayButton();
                    }
                });
    }

    private void cancelPromotionPayment() {
        verifyHandler.removeCallbacksAndMessages(null);
        if (campaignId == null || campaignId.isEmpty()) {
            updatePayButton();
            return;
        }
        cancelSubscription = promotionApi.cancelPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    campaignId = null;
                    paymentIntentClientSecret = null;
                    updatePayButton();
                }, error -> {
                    // A paid campaign must never be treated as cancelled.
                    if (campaignId != null && !campaignId.isEmpty()) {
                        verifyPromotionPayment(0);
                    } else {
                        updatePayButton();
                    }
                });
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
            // 20,015 km is approximately the greatest possible surface distance on Earth.
            if (Double.isFinite(value) && value > 0 && value <= 20015.0) return value;
        } catch (NumberFormatException ignored) { }
        return 10.0;
    }

    private void updatePayButton() {
        binding.payNowButton.setEnabled(quoteValid && audienceCount >= minimumRecipients
                && selectedRecipients >= minimumRecipients && selectedRecipients <= audienceCount
                && !services.isEmpty());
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
    protected void onDestroy() {
        super.onDestroy();
        Rx.safeUnsubscribe(profileSubscription, distanceAreaSubscription, policySubscription, audienceSubscription,
                quoteSubscription, checkoutSubscription, verifySubscription, cancelSubscription);
        verifyHandler.removeCallbacksAndMessages(null);
    }

    public static void start(Context context) {
        context.startActivity(new Intent(context, PromoteServiceActivity.class));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

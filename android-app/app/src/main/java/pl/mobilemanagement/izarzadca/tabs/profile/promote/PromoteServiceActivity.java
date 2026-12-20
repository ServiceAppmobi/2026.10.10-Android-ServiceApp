package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.content.Context;
import android.content.Intent;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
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
import pl.mobilemanagement.izarzadca.common.user.profile.UserProfile;
import pl.mobilemanagement.izarzadca.common.user.profile.UserService;
import pl.mobilemanagement.izarzadca.databinding.ActivityPromoteServiceBinding;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.service.model.ServiceModel;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.api.PromotionApi;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Subscription;

public class PromoteServiceActivity extends AppCompatActivity {

    @Inject UserService userService;
    @Inject PromotionApi promotionApi;

    private ActivityPromoteServiceBinding binding;
    private PaymentSheet paymentSheet;
    private Subscription profileSubscription;
    private Subscription policySubscription;
    private Subscription audienceSubscription;
    private Subscription quoteSubscription;
    private Subscription checkoutSubscription;
    private Subscription verifySubscription;

    private final List<ServiceModel> services = new ArrayList<>();
    private UserProfile profile;
    private int audienceCount;
    private int minimumRecipients = 10;
    private int maximumRecipients = 1000;
    private int selectedRecipients;
    private long quoteTotalMinor;
    private long minimumTotalMinor;
    private long unitAmountMinor;
    private String quoteCurrency = "brl";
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
        profileSubscription = userService.getProfileFromCacheAndApi()
                .compose(Rx.applySchedulers())
                .subscribe(user -> {
                    profile = user;
                    services.clear();
                    if (user.providedServices != null) services.addAll(user.providedServices);
                    List<String> names = new ArrayList<>();
                    for (ServiceModel service : services) names.add(service.name);
                    binding.serviceTypeSpinner.setAdapter(new ArrayAdapter<>(this,
                            android.R.layout.simple_list_item_1, names));
                    if (user.companyBusinessArea != null) {
                        binding.companyAreaSpinner.setText(user.companyBusinessArea, false);
                    }
                    if (services.isEmpty()) {
                        showMessage(getString(R.string.choose_service_type));
                        updatePayButton();
                    } else {
                        binding.serviceTypeSpinner.setText(names.get(0), false);
                        loadAudience();
                    }
                }, error -> {
                    showMessage(getString(R.string.promotion_error_generic));
                    updatePayButton();
                });
    }

    private void loadPromotionRules() {
        policySubscription = promotionApi.getPromotionPolicy()
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    minimumRecipients = Math.max(1, intValue(json, "minRecipients", "minimumRecipients", "minCustomerCount", "10"));
                    maximumRecipients = Math.max(minimumRecipients, intValue(json, "maxRecipients", "maximumRecipients", "maxCustomerCount", "1000"));
                    minimumTotalMinor = longValue(json, "minimumTotalAmountMinor", "minTotalAmountMinor", "0");
                    unitAmountMinor = longValue(json, "unitAmountMinor", "pricePerRecipientMinor", "0");
                    String currency = stringValue(json, "currency");
                    if (!currency.isEmpty()) quoteCurrency = currency.toLowerCase(Locale.ROOT);
                    currencyDecimals = Math.max(0, intValue(json, "currencyDecimals", "decimals", "minorUnitDigits", "2"));
                    paymentRequired = boolValue(json, "paymentRequired", paymentRequired);
                    refreshRecipientOptions();
                    if (audienceCount > 0) refreshQuote();
                }, error -> showMessage(getString(R.string.promotion_error_generic)));
    }

    private void loadAudience() {
        audienceSubscription = promotionApi.getPromotionAudience()
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    audienceCount = intValue(json, "recipientCount", "eligibleCustomers", "eligibleCount",
                            "potentialCustomers", "potentialCustomerCount", "customerCount", "count", "total");
                    binding.countOfPotentialCustomers.setText(String.valueOf(audienceCount));
                    int required = effectiveMinimumRecipients();
                    selectedRecipients = Math.min(Math.max(required, selectedRecipients), Math.min(audienceCount, maximumRecipients));
                    refreshRecipientOptions();
                    refreshQuote();
                }, error -> {
                    audienceCount = 0;
                    binding.countOfPotentialCustomers.setText("0");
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
        quoteValid = false;
        Rx.safeUnsubscribe(quoteSubscription);
        updatePayButton();
        if (services.isEmpty() || selectedRecipients < effectiveMinimumRecipients()
                || selectedRecipients > audienceCount) return;

        JsonObject request = new JsonObject();
        request.addProperty("recipientCount", selectedRecipients);
        quoteSubscription = promotionApi.getPromotionQuote(request)
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    quoteTotalMinor = longValue(json, "totalAmountMinor", "amountMinor", "amountCents", "0");
                    minimumTotalMinor = longValue(json, "minimumTotalAmountMinor", "minTotalAmountMinor", String.valueOf(minimumTotalMinor));
                    unitAmountMinor = longValue(json, "unitAmountMinor", "pricePerRecipientMinor", String.valueOf(unitAmountMinor));
                    String currency = stringValue(json, "currency");
                    if (!currency.isEmpty()) quoteCurrency = currency.toLowerCase(Locale.ROOT);
                    currencyDecimals = Math.max(0, intValue(json, "currencyDecimals", "decimals", "minorUnitDigits", String.valueOf(currencyDecimals)));
                    quotePriceId = stringValue(json, "priceId", "stripePriceId");
                    paymentRequired = boolValue(json, "paymentRequired", quoteTotalMinor > 0);
                    paymentAvailable = boolValue(json, "paymentAvailable", true);
                    int quoteMin = intValue(json, "minRecipients", "minimumRecipients", "minCustomerCount", String.valueOf(minimumRecipients));
                    minimumRecipients = Math.max(minimumRecipients, quoteMin);
                    if (unitAmountMinor <= 0 && quoteTotalMinor > 0 && selectedRecipients > 0) {
                        unitAmountMinor = Math.max(1, Math.round((double) quoteTotalMinor / selectedRecipients));
                    }
                    if (selectedRecipients < effectiveMinimumRecipients() && audienceCount >= effectiveMinimumRecipients()) {
                        selectedRecipients = effectiveMinimumRecipients();
                        quoteValid = false;
                        refreshRecipientOptions();
                        refreshQuote();
                        return;
                    }
                    checkoutKey = UUID.randomUUID().toString();
                    if (quoteTotalMinor > 0 || !paymentRequired) {
                        quoteValid = true;
                        binding.totalPriceText.setText(formatAmount(quoteTotalMinor, quoteCurrency));
                    } else {
                        binding.totalPriceText.setText("—");
                    }
                    updatePayButton();
                }, error -> {
                    quoteValid = false;
                    binding.totalPriceText.setText("—");
                    updatePayButton();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void startCheckout() {
        if (!quoteValid || services.isEmpty() || selectedRecipients < effectiveMinimumRecipients()) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        ServiceModel selected = null;
        String selectedName = binding.serviceTypeSpinner.getText().toString();
        for (ServiceModel service : services) if (service.name.equals(selectedName)) selected = service;
        if (selected == null || selected.serviceId == null || selected.serviceId.isEmpty()) {
            showMessage(getString(R.string.choose_service_type));
            return;
        }

        JsonObject request = new JsonObject();
        request.addProperty("serviceId", selected.serviceId);
        request.addProperty("recipientCount", selectedRecipients);
        request.addProperty("expectedTotalAmountMinor", quoteTotalMinor);
        request.addProperty("expectedCurrency", quoteCurrency);
        request.addProperty("expectedPaymentRequired", paymentRequired);
        request.addProperty("idempotencyKey", checkoutKey);
        if (!quotePriceId.isEmpty()) request.addProperty("expectedPriceId", quotePriceId);

        binding.payNowButton.setEnabled(false);
        checkoutSubscription = promotionApi.createPromotionCheckout(request)
                .compose(Rx.applySchedulers())
                .subscribe(json -> handleCheckout(json), error -> {
                    checkoutKey = UUID.randomUUID().toString();
                    updatePayButton();
                    showMessage(getString(R.string.promotion_error_generic));
                });
    }

    private void handleCheckout(JsonObject json) {
        campaignId = stringValue(json, "campaignId", "promotionCampaignId", "id");
        paymentIntentClientSecret = stringValue(json, "clientSecret", "paymentIntentClientSecret");
        String currency = stringValue(json, "currency");
        if (!currency.isEmpty()) quoteCurrency = currency.toLowerCase(Locale.ROOT);
        boolean requiresPayment = boolValue(json, "paymentRequired", true);
        boolean waived = boolValue(json, "feeWaived", false);
        if (!requiresPayment || waived) {
            verifyCampaign();
            return;
        }
        if ("brl".equalsIgnoreCase(quoteCurrency)) {
            if (campaignId == null || campaignId.isEmpty()) {
                updatePayButton();
                showMessage(getString(R.string.promotion_error_generic));
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Wybierz metodę płatności")
                    .setItems(new String[]{"PIX", "Karta / Google Pay"}, (dialog, which) -> {
                        if (which == 0) {
                            PromotionPixActivity.startForResult(this, campaignId,
                                    profile == null ? "" : profile.companyName,
                                    profile == null ? "" : profile.email,
                                    profile == null ? "" : profile.nip);
                        } else {
                            presentCardPayment(json);
                        }
                    })
                    .setOnCancelListener(dialog -> {
                        cancelCampaign();
                        updatePayButton();
                    })
                    .show();
            return;
        }
        presentCardPayment(json);
    }

    private void presentCardPayment(JsonObject json) {
        if (paymentIntentClientSecret == null || paymentIntentClientSecret.isEmpty()) {
            updatePayButton();
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        String publishableKey = stringValue(json, "publishableKey", "stripePublishableKey");
        if (publishableKey.isEmpty()) publishableKey = BuildConfig.STRIPE_PUBLISHABLE_KEY;
        com.stripe.android.PaymentConfiguration.init(getApplicationContext(), publishableKey);

        PaymentSheet.Configuration.Builder config = new PaymentSheet.Configuration.Builder("ServiceApp")
                .allowsDelayedPaymentMethods(true)
                .googlePay(new PaymentSheet.GooglePayConfiguration(
                        "production".equalsIgnoreCase(BuildConfig.FLAVOR)
                                ? PaymentSheet.GooglePayConfiguration.Environment.Production
                                : PaymentSheet.GooglePayConfiguration.Environment.Test,
                        "ES"));
        String customerId = stringValue(json, "customerId", "stripeCustomerId");
        String ephemeralKey = stringValue(json, "ephemeralKeySecret", "ephemeralKey", "customerEphemeralKeySecret");
        if (json.has("customer") && json.get("customer").isJsonObject()) {
            JsonObject customer = json.getAsJsonObject("customer");
            if (customerId.isEmpty()) customerId = stringValue(customer, "id");
            if (ephemeralKey.isEmpty()) ephemeralKey = stringValue(customer, "ephemeralKeySecret", "ephemeralKey");
        }
        if (!customerId.isEmpty() && !ephemeralKey.isEmpty()) {
            config.customer(new PaymentSheet.CustomerConfiguration(customerId, ephemeralKey));
        }
        paymentSheet.presentWithPaymentIntent(paymentIntentClientSecret, config.build());
    }

    private void onPaymentSheetResult(PaymentSheetResult result) {
        if (result instanceof PaymentSheetResult.Completed) {
            verifyCampaign();
        } else if (result instanceof PaymentSheetResult.Failed) {
            cancelCampaign();
            showMessage(getString(R.string.promotion_error_generic));
        } else {
            cancelCampaign();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PromotionPixActivity.REQUEST_CODE) {
            if (resultCode == Activity.RESULT_OK) verifyCampaign();
            else { cancelCampaign(); updatePayButton(); }
        }
    }

    private void verifyCampaign() {
        if (campaignId == null || campaignId.isEmpty()) {
            showMessage(getString(R.string.promotion_error_generic));
            return;
        }
        verifySubscription = promotionApi.verifyPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    campaignId = null;
                    showMessage("Promocja została potwierdzona.");
                    finish();
                }, error -> showMessage(getString(R.string.promotion_error_generic)));
    }

    private void cancelCampaign() {
        if (campaignId == null || campaignId.isEmpty()) return;
        String id = campaignId;
        campaignId = null;
        checkoutKey = UUID.randomUUID().toString();
        promotionApi.cancelPromotionCampaign(id)
                .compose(Rx.applySchedulers())
                .subscribe(json -> { }, error -> { });
    }

    private void updatePayButton() {
        binding.payNowButton.setEnabled(quoteValid && (!paymentRequired || paymentAvailable) && audienceCount >= effectiveMinimumRecipients()
                && selectedRecipients >= effectiveMinimumRecipients() && !services.isEmpty());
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
        Rx.safeUnsubscribe(profileSubscription, policySubscription, audienceSubscription,
                quoteSubscription, checkoutSubscription, verifySubscription);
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

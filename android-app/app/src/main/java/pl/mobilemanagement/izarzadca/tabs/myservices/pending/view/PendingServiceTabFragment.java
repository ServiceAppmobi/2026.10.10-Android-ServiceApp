package pl.mobilemanagement.izarzadca.tabs.myservices.pending.view;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.crashlytics.FirebaseCrashlytics;
import com.stripe.android.paymentsheet.PaymentSheet;
import com.stripe.android.paymentsheet.PaymentSheetResult;
import com.stripe.android.PaymentConfiguration;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.List;
import java.util.Locale;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.BeginPaymentRequest;
import pl.mobilemanagement.izarzadca.common.model.api.OrderId;
import pl.mobilemanagement.izarzadca.common.user.profile.OrderAcceptCost;
import pl.mobilemanagement.izarzadca.databinding.RecyclerViewFrameBinding;
import pl.mobilemanagement.izarzadca.tabs.myservices.ServiceDetailsClickListener;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.ServiceFragment;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.ServiceOrder;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.ProviderOrdersApi;
import pl.mobilemanagement.izarzadca.tabs.myservices.detail.OrderDetailsActivity;
import pl.mobilemanagement.izarzadca.tabs.myservices.detail.OrderServiceType;
import pl.mobilemanagement.izarzadca.tabs.myservices.di.DaggerMyServicesComponent;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.PendingServiceOrder;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentAnswer;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentInformationModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentMethodsModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentModel;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi;
import pl.mobilemanagement.izarzadca.tools.EarthlyLoadingDialog;
import pl.mobilemanagement.izarzadca.tools.LCE;
import pl.mobilemanagement.izarzadca.tools.Recycler;
import pl.mobilemanagement.izarzadca.tools.api.ApiErrorDialogHelper;
import pl.mobilemanagement.izarzadca.tools.api.progress.ProgressHelper;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.PromoteServiceActivity;
import pl.mobilemanagement.izarzadca.tabs.profile.ServiceAreaDialog;
import rx.Observable;
import rx.Subscription;
import rx.functions.Action1;
import timber.log.Timber;

public class PendingServiceTabFragment extends ServiceFragment<PendingServiceOrder> implements
        LCE<PendingServiceOrder>,
        ServiceDetailsClickListener, ServiceDecisionClickListener, View.OnClickListener {

    public Subscription loadListSubscriber;

    public Subscription loadStripeInformationSubscriber;

    public Subscription loadPaymentInfoSubscriber;

    public Subscription loadPaymentMethodsSubscriber;

    public Subscription payUsingMethodSubscriber;

    public Subscription addUserToStripeSubscriber;

    public Subscription acceptSubscription;

    public Subscription userSubscription;

    public Subscription checkoutSubscription;

    private Subscription verifyAcceptanceSubscriber;

    public Subscription rejectSubscription;

    private PaymentSheet paymentSheet;

    @Inject
    ProviderOrdersApi providerOrdersApi;

    @Inject
    ProfileApi profileApi;

    public Observable<List<PendingServiceOrder>> pendingServicesObservable = Observable.defer(this::createPendingServiceObservable).share();

    private EarthlyLoadingDialog earthlyDialog;

    private String selectedOrderId;
    private String selectedAcceptanceId;
    private ProviderOrdersApi.AcceptanceCheckoutResponse currentAcceptanceCheckout;
    private AlertDialog pixDialog;
    private String currentPixCode;
    private boolean verifyingPix;
    private String verifyingOrderId;
    private String verifyingAcceptanceId;
    private boolean creatingAcceptancePix;
    private final Handler pixHandler = new Handler(Looper.getMainLooper());
    private final Runnable pixPollRunnable = new Runnable() {
        @Override public void run() {
            if (pixDialog != null && pixDialog.isShowing()) {
                if (!verifyingPix) verifyAcceptancePayment(false);
                pixHandler.postDelayed(this, 5000L);
            }
        }
    };

    private final Action1<Throwable> onErrorAction = throwable -> {
        FirebaseCrashlytics.getInstance().recordException(throwable);

        FirebaseCrashlytics.getInstance().log(throwable.toString());
        ProgressHelper.safeDismiss(earthlyDialog);
        ApiErrorDialogHelper.show(getContext(), throwable);
    };

    private final PendingServiceAdapter pendingServicesAdapter = new PendingServiceAdapter(this, this);

    private RecyclerViewFrameBinding binding;
    private boolean showingEmptyState;

    public PendingServiceTabFragment() {
        DaggerMyServicesComponent.builder().applicationComponent(App.component).build().inject(this);
    }

    @Override
    public int getTitleResource() {
        return R.string.my_services_tab_wait;
    }

    @Override
    protected int getLayout() {
        return R.layout.recycler_view_frame;
    }

    private void fetchPendingService() {
        Rx.safeUnsubscribe(loadListSubscriber);
        pendingServicesObservable
                .compose(Rx.applyLCE(this))
                .compose(Rx.applyDataLoader(this))
                .subscribe(orders -> {
                }, Throwable::new);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            selectedOrderId = savedInstanceState.getString("acceptance_payment_order_id");
            selectedAcceptanceId = savedInstanceState.getString("acceptance_payment_acceptance_id");
            currentPixCode = savedInstanceState.getString("acceptance_payment_pix_code");
        }
        paymentSheet = new PaymentSheet(this, this::onPaymentSheetResult);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        if (selectedOrderId != null) outState.putString("acceptance_payment_order_id", selectedOrderId);
        if (selectedAcceptanceId != null) outState.putString("acceptance_payment_acceptance_id", selectedAcceptanceId);
        if (currentPixCode != null) outState.putString("acceptance_payment_pix_code", currentPixCode);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        binding = RecyclerViewFrameBinding.bind(view);
        initRecyclerView();
        fetchPendingService();
        binding.btnRefresh.setOnClickListener(this);
        binding.btnModifyServiceArea.setOnClickListener(v -> ServiceAreaDialog.show(requireActivity(), this::fetchPendingService));
        restorePixCheckoutIfNeeded();
    }

    @Override
    public void onDestroyView() {
        Rx.safeUnsubscribe(verifyAcceptanceSubscriber);
        verifyAcceptanceSubscriber = null;
        verifyingPix = false;
        verifyingOrderId = null;
        verifyingAcceptanceId = null;
        pixHandler.removeCallbacks(pixPollRunnable);
        if (pixDialog != null && pixDialog.isShowing()) pixDialog.dismiss();
        pixDialog = null;
        super.onDestroyView();
        Rx.safeUnsubscribe(
                loadListSubscriber,
                acceptSubscription,
                userSubscription,
                checkoutSubscription,
                rejectSubscription,
                addUserToStripeSubscriber,
                loadStripeInformationSubscriber,
                loadPaymentInfoSubscriber,
                loadPaymentMethodsSubscriber,
                payUsingMethodSubscriber
        );
    }

    @NonNull
    private Observable<List<PendingServiceOrder>> createPendingServiceObservable() {
        return providerOrdersApi.getPendingOrders()
                .compose(Rx.applySchedulers());
    }

    private void initRecyclerView() {
        binding.listRecyclerView.setAdapter(pendingServicesAdapter);
    }


    @Override
    public void onRejectClick(String orderId) {
        rejectSubscription = providerOrdersApi.rejectOrder(new OrderId(orderId))
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(aVoid -> fetchPendingService(),
                        throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    @Override
    public Observable<List<PendingServiceOrder>> getOrdersObservable() {
        return pendingServicesObservable;
    }

    @Override
    public Observable<ServiceOrder> orderClickObservable() {
        return pendingServicesAdapter.orderObservable();
    }

    @Override
    public void setData(List<PendingServiceOrder> data) {
        pendingServicesAdapter.setDataList(data);
    }

    @Override
    public void showProgressBar() {
        binding.errorGroup.setVisibility(View.GONE);
        if (earthlyDialog != null) {
            ProgressHelper.safeDismiss(earthlyDialog);
        }
        earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager());
        //        progressBar.setVisibility(View.VISIBLE);
    }

    @Override
    public void hideProgressBar() {
        ProgressHelper.safeDismiss(earthlyDialog);
        //        progressBar.setVisibility(View.GONE);
    }

    @Override
    public void hideError() {
        showingEmptyState = false;
        binding.errorGroup.setVisibility(View.GONE);
        binding.btnRefresh.setVisibility(View.GONE);
        binding.btnModifyServiceArea.setVisibility(View.GONE);
        binding.promoteMyServiceEnquiryButton.setVisibility(View.GONE);
        binding.listRecyclerView.setVisibility(View.VISIBLE);
    }

    @Override
    public void showEmptyListError() {
        showingEmptyState = true;
        binding.errorGroup.setVisibility(View.VISIBLE);
        binding.listError.setText(R.string.pending_orders_empty);
        binding.btnRefresh.setVisibility(View.VISIBLE);
        binding.btnModifyServiceArea.setVisibility(View.VISIBLE);
        binding.listRecyclerView.setVisibility(View.GONE);

        userSubscription = profileApi.getOrderAcceptCost()
                .compose(Rx.applySchedulers())
                .subscribe(this::showPromoteMyServiceButton,
                        throwable -> Timber.e(throwable.toString()));
    }

    @Override
    public void showConnectionError() {
        showingEmptyState = false;
        binding.errorGroup.setVisibility(View.VISIBLE);
        binding.listError.setText(R.string.list_view_connection_error);
        binding.btnRefresh.setVisibility(View.VISIBLE);
        binding.btnModifyServiceArea.setVisibility(View.GONE);
        binding.promoteMyServiceEnquiryButton.setVisibility(View.GONE);
    }

    private void showPromoteMyServiceButton(OrderAcceptCost orderAcceptCost) {
        if (showingEmptyState && orderAcceptCost != null && orderAcceptCost.value) {
            binding.promoteMyServiceEnquiryButton.setVisibility(View.VISIBLE);
            binding.promoteMyServiceEnquiryButton.setOnClickListener(v -> PromoteServiceActivity.start(requireContext()));
        } else binding.promoteMyServiceEnquiryButton.setVisibility(View.GONE);
    }

    @Override
    public void onOrderDetailsClick(String orderId, OrderServiceType orderType) {
        OrderDetailsActivity.start(getContext(), orderId, orderType);
    }

    /*@Override
    public void onTargetNotification(Observable<Message> oMessage) {
        oMessage.subscribe(message -> fetchPendingService());
    }

    @Override
    public void onMismatchTargetNotification(Observable<Message> oMessage) {

    }

    @Override
    public boolean matchesTarget(String key) {
        return PushType.parseOf(key) == PushType.PROVIDER_NEW_PENDING;
    }*/

    private void showDetailOrder(String orderId) {
        FirebaseCrashlytics.getInstance().log("Service" + "showDetailOrder()");
        onOrderDetailsClick(orderId, OrderServiceType.DURING);
        fetchPendingService();
        ProgressHelper.safeDismiss(earthlyDialog);
    }

    @Override
    public void onPayClick(String orderId) {
        startAcceptanceCheckout(orderId);
    }

    @Override
    public void onAcceptWithoutPayment(String orderId) {
        startAcceptanceCheckout(orderId);
    }

    private void addUserToStripe() {
        addUserToStripeSubscriber = providerOrdersApi.addUserToStripe()
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(aVoid -> getMethodsList(), throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    private void getMethodsList() {
        loadPaymentMethodsSubscriber = providerOrdersApi.getPaymentMethodsList()
                .compose(Rx.applySchedulers())
                .subscribe(this::sendSelectedMethod, throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    private void sendSelectedMethod(StripePaymentMethodsModel stripePaymentMethodsModel) {
        if (!stripePaymentMethodsModel.data.isEmpty()) {
            loadPaymentInfoSubscriber = providerOrdersApi.getPaymentInfo()
                    .compose(Rx.applySchedulers())
                    .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                    .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                    .subscribe(info -> openStripeDialog(info, stripePaymentMethodsModel.data.get(0).id), throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
        } else getStripePaymentInformation();
    }

    private void openStripeDialog(StripePaymentInformationModel info, String stripePaymentId) {
        new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.payment_confirmation_title))
                .setMessage(String.format(getString(R.string.payment_confirmation_description), info.currency, info.amount, info.brand, info.last4))
                .setCancelable(true)
                .setPositiveButton(R.string.registration_confirm_password_btn, (dialog, id) -> payUsingPaymentMethod(stripePaymentId))
                .setNeutralButton(getString(R.string.payment_use_another_card), (dialog, id) -> getStripePaymentInformation())
                .show();
    }

    private void payUsingPaymentMethod(String id) {
        payUsingMethodSubscriber = providerOrdersApi.payUsingPaymentMethod(id, selectedOrderId)
                .compose(Rx.applySchedulers())
                .subscribe(this::isPaymentAccepted, throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    private void isPaymentAccepted(StripePaymentAnswer answer) {
        if (answer != null) {
            if (answer.id != null) {
                onAcceptOrder(selectedOrderId);
                Toast.makeText(requireContext(), getString(R.string.payment_message_ok), Toast.LENGTH_LONG).show();
            } else Toast.makeText(requireContext(), answer.message, Toast.LENGTH_LONG).show();
        }
    }

    private void getStripePaymentInformation() {
        loadStripeInformationSubscriber = providerOrdersApi.getStripePaymentInformation(new BeginPaymentRequest(selectedOrderId))
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(this::presentPaymentSheet, throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    private void presentPaymentSheet(StripePaymentModel paymentModel) {
        paymentSheet.presentWithPaymentIntent(
                paymentModel.clientSecret,
                new PaymentSheet.Configuration(
                        getString(R.string.summary_order),
                        new PaymentSheet.CustomerConfiguration(
                                paymentModel.customerId,
                                paymentModel.ephemeralKey
                        )
                )
        );
    }

    private void onPaymentSheetResult(final PaymentSheetResult paymentSheetResult) {
        if (paymentSheetResult instanceof PaymentSheetResult.Canceled) {
            cancelAcceptancePayment();
            Toast.makeText(requireContext(), getString(R.string.payment_canceled), Toast.LENGTH_LONG).show();
        } else if (paymentSheetResult instanceof PaymentSheetResult.Failed) {
            Toast.makeText(requireContext(), getString(R.string.payment_failed), Toast.LENGTH_LONG).show();
            Timber.e(((PaymentSheetResult.Failed) paymentSheetResult).getError(), "Got error: ");
        } else if (paymentSheetResult instanceof PaymentSheetResult.Completed) {
            verifyAcceptancePayment(true);
        }
    }

    /** Mirrors iOS PaymentHelper.startAcceptancePayment against the shared EU WebService. */
    private void startAcceptanceCheckout(String orderId) {
        // A fast second tap must replace the first request. Otherwise its late
        // response can pair order A's acceptance ID with order B's selected ID.
        Rx.safeUnsubscribe(checkoutSubscription, loadStripeInformationSubscriber);
        loadStripeInformationSubscriber = null;
        pixHandler.removeCallbacks(pixPollRunnable);
        if (pixDialog != null && pixDialog.isShowing()) pixDialog.dismiss();
        pixDialog = null;
        currentPixCode = null;
        currentAcceptanceCheckout = null;
        verifyingPix = false;
        verifyingOrderId = null;
        verifyingAcceptanceId = null;
        creatingAcceptancePix = false;
        selectedOrderId = orderId;
        selectedAcceptanceId = null;
        final String requestedOrderId = orderId;
        checkoutSubscription = providerOrdersApi.acceptanceCheckout(new OrderId(requestedOrderId))
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(checkout -> {
                    // Ignore any response already queued when another order was selected.
                    if (!requestedOrderId.equals(selectedOrderId)) return;
                    String status = checkout.status == null ? "" : checkout.status.toLowerCase(Locale.US);
                    if (Boolean.FALSE.equals(checkout.paymentRequired) ||
                            status.equals("accepted") || status.equals("paid") || status.equals("succeeded")) {
                        completeAcceptance(requestedOrderId, null);
                        return;
                    }
                    currentAcceptanceCheckout = checkout;
                    selectedAcceptanceId = checkout.resolvedAcceptanceId();
                    if (selectedAcceptanceId == null || selectedAcceptanceId.isEmpty()) {
                        ApiErrorDialogHelper.show(getContext(), new IllegalStateException("Missing acceptance ID from checkout."));
                        return;
                    }
                    if ("BRL".equalsIgnoreCase(checkout.currency)) {
                        showPixOrCardChoice(checkout);
                    } else {
                        presentAcceptanceCard(checkout);
                    }
                }, throwable -> {
                    if (requestedOrderId.equals(selectedOrderId)) onErrorAction.call(throwable);
                });
    }

    private void showPixOrCardChoice(ProviderOrdersApi.AcceptanceCheckoutResponse checkout) {
        int minor = checkout.totalAmountMinor != null ? checkout.totalAmountMinor :
                (checkout.amountCents != null ? checkout.amountCents : (checkout.amount != null ? checkout.amount : 0));
        String amountText = minor > 0 ? String.format(Locale.US, "R$ %.2f", minor / 100.0) : null;
        new AlertDialog.Builder(requireContext())
                .setTitle("Wybierz metodę płatności")
                .setMessage(amountText == null ? "PIX lub karta Stripe" : amountText + "\nPIX lub karta Stripe")
                .setPositiveButton("PIX", (dialog, which) -> showPixPayerForm())
                .setNeutralButton("Karta", (dialog, which) -> presentAcceptanceCard(checkout))
                .setNegativeButton("Anuluj", (dialog, which) -> cancelAcceptancePayment())
                .show();
    }

    private void presentAcceptanceCard(ProviderOrdersApi.AcceptanceCheckoutResponse checkout) {
        String clientSecret = checkout.resolvedClientSecret();
        String customerId = checkout.resolvedCustomerId();
        String ephemeralKey = checkout.resolvedEphemeralKey();
        if (clientSecret == null || clientSecret.isEmpty()) {
            ApiErrorDialogHelper.show(getContext(), new IllegalStateException("Stripe checkout response is incomplete."));
            return;
        }
        try {
            String key = checkout.publishableKey;
            if (key != null && !key.trim().isEmpty()) {
                PaymentConfiguration.init(requireContext(), key.trim());
            }
            PaymentSheet.Configuration.Builder configuration = new PaymentSheet.Configuration.Builder("ServiceApp");
            if (customerId != null && !customerId.isEmpty() && ephemeralKey != null && !ephemeralKey.isEmpty()) {
                configuration.customer(new PaymentSheet.CustomerConfiguration(customerId, ephemeralKey));
            }
            paymentSheet.presentWithPaymentIntent(clientSecret, configuration.build());
        } catch (Exception e) {
            ApiErrorDialogHelper.show(getContext(), e);
        }
    }

    private void showPixPayerForm() {
        LinearLayout form = new LinearLayout(requireContext());
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        form.setPadding(pad, pad / 2, pad, 0);
        EditText name = new EditText(requireContext());
        name.setHint("Imię i nazwisko");
        name.setSingleLine(true);
        EditText email = new EditText(requireContext());
        email.setHint("E-mail");
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setSingleLine(true);
        EditText taxId = new EditText(requireContext());
        taxId.setHint("CPF lub CNPJ");
        taxId.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        taxId.setSingleLine(true);
        form.addView(name);
        form.addView(email);
        form.addView(taxId);
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("Dane do płatności PIX")
                .setMessage("Podaj dane płatnika, aby wygenerować kod PIX.")
                .setView(form)
                .setPositiveButton("Generuj QR", null)
                .setNeutralButton("Zapłać kartą", (d, which) -> {
                    if (currentAcceptanceCheckout != null) presentAcceptanceCard(currentAcceptanceCheckout);
                })
                .setNegativeButton("Anuluj", (d, which) -> cancelAcceptancePayment())
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String payerName = name.getText().toString().trim();
            String payerEmail = email.getText().toString().trim();
            String normalizedTaxId = normalizeBrazilianTaxId(taxId.getText().toString());
            if (payerName.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(payerEmail).matches() || normalizedTaxId == null) {
                Toast.makeText(requireContext(), "Wprowadź poprawne imię, e-mail i CPF/CNPJ.", Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            createAcceptancePix(payerName, payerEmail, normalizedTaxId);
        }));
        dialog.show();
    }

    private String normalizeBrazilianTaxId(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("\\D", "");
        if (digits.length() == 11) {
            if (digits.matches("(.)\\1{10}")) return null;
            int sum = 0;
            for (int i = 0; i < 9; i++) sum += (digits.charAt(i) - '0') * (10 - i);
            int d1 = 11 - (sum % 11); if (d1 >= 10) d1 = 0;
            if (d1 != digits.charAt(9) - '0') return null;
            sum = 0;
            for (int i = 0; i < 10; i++) sum += (digits.charAt(i) - '0') * (11 - i);
            int d2 = 11 - (sum % 11); if (d2 >= 10) d2 = 0;
            return d2 == digits.charAt(10) - '0' ? digits : null;
        }
        if (digits.length() == 14) {
            if (digits.matches("(.)\\1{13}")) return null;
            int[] w1 = {5,4,3,2,9,8,7,6,5,4,3,2};
            int sum = 0;
            for (int i = 0; i < 12; i++) sum += (digits.charAt(i) - '0') * w1[i];
            int rem = sum % 11, d1 = rem < 2 ? 0 : 11 - rem;
            if (d1 != digits.charAt(12) - '0') return null;
            int[] w2 = {6,5,4,3,2,9,8,7,6,5,4,3,2};
            sum = 0;
            for (int i = 0; i < 13; i++) sum += (digits.charAt(i) - '0') * w2[i];
            rem = sum % 11;
            int d2 = rem < 2 ? 0 : 11 - rem;
            return d2 == digits.charAt(13) - '0' ? digits : null;
        }
        return null;
    }

    private void createAcceptancePix(String payerName, String payerEmail, String taxId) {
        if (creatingAcceptancePix || selectedOrderId == null || selectedAcceptanceId == null) return;
        creatingAcceptancePix = true;
        final String requestOrderId = selectedOrderId;
        final String requestAcceptanceId = selectedAcceptanceId;
        ProviderOrdersApi.AcceptancePixRequest request = new ProviderOrdersApi.AcceptancePixRequest(
                requestOrderId, requestAcceptanceId, payerName, payerEmail, taxId);
        loadStripeInformationSubscriber = providerOrdersApi.createAcceptancePix(request)
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(session -> {
                    if (!requestOrderId.equals(selectedOrderId) || !requestAcceptanceId.equals(selectedAcceptanceId)) return;
                    creatingAcceptancePix = false;
                    String status = session.status == null ? "" : session.status.toLowerCase(Locale.US);
                    if (status.equals("paid") || status.equals("succeeded")) {
                        verifyAcceptancePayment(true);
                    } else if (session.pixCode == null || session.pixCode.isEmpty()) {
                        Toast.makeText(requireContext(), "Serwer nie zwrócił kodu PIX.", Toast.LENGTH_LONG).show();
                    } else {
                        showPixQr(session.pixCode);
                    }
                }, error -> {
                    if (requestOrderId.equals(selectedOrderId) && requestAcceptanceId.equals(selectedAcceptanceId)) {
                        creatingAcceptancePix = false;
                        onErrorAction.call(error);
                    }
                });
    }

    /**
     * Rebuild the PIX QR after activity/fragment recreation. The backend
     * acceptance IDs and copy-and-paste code are saved together, then polling
     * resumes against that exact order/acceptance pair.
     */
    private void restorePixCheckoutIfNeeded() {
        if (currentPixCode == null || currentPixCode.isEmpty() ||
                selectedOrderId == null || selectedAcceptanceId == null) return;
        showPixQr(currentPixCode);
        verifyAcceptancePayment(false);
    }

    private void showPixQr(String pixCode) {
        currentPixCode = pixCode;
        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad, pad, pad);
        ImageView qr = new ImageView(requireContext());
        int qrSize = (int) (220 * getResources().getDisplayMetrics().density);
        qr.setLayoutParams(new LinearLayout.LayoutParams(qrSize, qrSize));
        try {
            com.google.zxing.common.BitMatrix matrix = new QRCodeWriter().encode(pixCode, BarcodeFormat.QR_CODE, 420, 420);
            Bitmap bitmap = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 420; x++) for (int y = 0; y < 420; y++) {
                bitmap.setPixel(x, y, matrix.get(x, y) ? android.graphics.Color.BLACK : android.graphics.Color.WHITE);
            }
            qr.setImageBitmap(bitmap);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Nie udało się utworzyć kodu QR.", Toast.LENGTH_LONG).show();
        }
        content.addView(qr);
        TextView code = new TextView(requireContext());
        code.setText(pixCode);
        code.setTextIsSelectable(true);
        code.setTextSize(11f);
        code.setPadding(0, pad, 0, pad);
        content.addView(code);
        pixDialog = new AlertDialog.Builder(requireContext())
                .setTitle("PIX — Copia e Cola")
                .setMessage("Zeskanuj kod QR lub skopiuj kod PIX. Płatność zostanie sprawdzona automatycznie.")
                .setView(content)
                .setPositiveButton("Kopiuj kod", null)
                .setNeutralButton("Sprawdź płatność", null)
                .setNegativeButton("Zamknij", null)
                .create();
        pixDialog.setOnShowListener(dialog -> {
            pixDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("ServiceApp PIX", currentPixCode));
                Toast.makeText(requireContext(), "Kod PIX skopiowany.", Toast.LENGTH_SHORT).show();
            });
            pixDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> verifyAcceptancePayment(true));
        });
        pixDialog.setOnDismissListener(dialog -> pixHandler.removeCallbacks(pixPollRunnable));
        pixDialog.show();
        pixHandler.postDelayed(pixPollRunnable, 5000L);
    }

    private void verifyAcceptancePayment(boolean showPendingMessage) {
        final String orderId = selectedOrderId;
        final String acceptanceId = selectedAcceptanceId;
        if (verifyingPix || orderId == null || acceptanceId == null) return;
        verifyingPix = true;
        verifyingOrderId = orderId;
        verifyingAcceptanceId = acceptanceId;
        Rx.safeUnsubscribe(verifyAcceptanceSubscriber);
        verifyAcceptanceSubscriber = providerOrdersApi.verifyAcceptance(new ProviderOrdersApi.AcceptanceVerifyRequest(orderId, acceptanceId))
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    // Ignore a late response before touching the active checkout's guard.
                    if (!orderId.equals(verifyingOrderId) || !acceptanceId.equals(verifyingAcceptanceId)) return;
                    verifyingPix = false;
                    verifyingOrderId = null;
                    verifyingAcceptanceId = null;
                    if (!orderId.equals(selectedOrderId) || !acceptanceId.equals(selectedAcceptanceId)) return;
                    String status = result.status == null ? "" : result.status.toLowerCase(Locale.US);
                    if (Boolean.TRUE.equals(result.paid) || Boolean.TRUE.equals(result.accepted) ||
                            status.equals("paid") || status.equals("succeeded") || status.equals("active") ||
                            status.equals("accepted") || status.equals("completed")) {
                        if (isAdded() && getView() != null) completeAcceptance(orderId, acceptanceId);
                    } else if (showPendingMessage && isAdded()) {
                        Toast.makeText(requireContext(), "Płatność PIX nie została jeszcze potwierdzona.", Toast.LENGTH_SHORT).show();
                    }
                }, error -> {
                    if (!orderId.equals(verifyingOrderId) || !acceptanceId.equals(verifyingAcceptanceId)) return;
                    verifyingPix = false;
                    verifyingOrderId = null;
                    verifyingAcceptanceId = null;
                    if (orderId.equals(selectedOrderId) && acceptanceId.equals(selectedAcceptanceId) && showPendingMessage && isAdded()) ApiErrorDialogHelper.show(getContext(), error);
                });
    }

    private void cancelAcceptancePayment() {
        if (selectedOrderId == null || selectedAcceptanceId == null) return;
        pixHandler.removeCallbacks(pixPollRunnable);
        providerOrdersApi.cancelAcceptance(new ProviderOrdersApi.AcceptanceVerifyRequest(selectedOrderId, selectedAcceptanceId))
                .compose(Rx.applySchedulers())
                .subscribe(ignored -> {
                    if (isAdded() && getView() != null) fetchPendingService();
                }, error -> Timber.e(error, "Cancel acceptance failed"));
    }

    private void completeAcceptance() {
        completeAcceptance(selectedOrderId, selectedAcceptanceId);
    }

    private void completeAcceptance(String orderId, String acceptanceId) {
        if (orderId == null || !orderId.equals(selectedOrderId) ||
                (acceptanceId != null && !acceptanceId.equals(selectedAcceptanceId))) return;
        pixHandler.removeCallbacks(pixPollRunnable);
        verifyingPix = false;
        verifyingOrderId = null;
        verifyingAcceptanceId = null;
        if (pixDialog != null && pixDialog.isShowing()) pixDialog.dismiss();
        pixDialog = null;
        currentPixCode = null;
        currentAcceptanceCheckout = null;
        selectedOrderId = null;
        selectedAcceptanceId = null;
        creatingAcceptancePix = false;
        if (isAdded()) {
            Toast.makeText(requireContext(), getString(R.string.payment_message_ok), Toast.LENGTH_LONG).show();
            showDetailOrder(orderId);
        }
    }

    private void onAcceptOrder(String orderId) {
        acceptSubscription = providerOrdersApi.acceptOrder(new OrderId(orderId))
                .compose(Rx.applySchedulers())
                .doOnSubscribe(() -> earthlyDialog = ProgressHelper.showEarthly(getChildFragmentManager()))
                .doOnUnsubscribe(() -> ProgressHelper.safeDismiss(earthlyDialog))
                .subscribe(aVoid -> showDetailOrder(orderId)
                        , throwable -> ApiErrorDialogHelper.show(getContext(), throwable));
    }

    @Override
    public void onClick(View v) {
        if (v == binding.btnRefresh)
            fetchPendingService();
    }
}

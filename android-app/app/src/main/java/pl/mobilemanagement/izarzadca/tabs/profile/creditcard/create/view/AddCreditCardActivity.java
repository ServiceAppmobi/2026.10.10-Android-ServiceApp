package pl.mobilemanagement.izarzadca.tabs.profile.creditcard.create.view;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import javax.inject.Inject;

import com.stripe.android.paymentsheet.PaymentSheet;
import com.stripe.android.paymentsheet.PaymentSheetResult;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.databinding.ActivityAddCardBinding;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi;
import pl.mobilemanagement.izarzadca.tabs.profile.creditcard.create.model.StripeSetupIntentModel;
import pl.mobilemanagement.izarzadca.tabs.profile.di.DaggerProfileComponent;
import pl.mobilemanagement.izarzadca.tools.api.ApiErrorDialogHelper;
import pl.mobilemanagement.izarzadca.tools.api.progress.ProgressDialog;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Subscription;

public class AddCreditCardActivity extends AppCompatActivity {
    private static final String USER_NAME = "USER_NAME_KEY";
    private static final String USER_SURNAME = "USER_SURNAME_KEY";

    @Inject
    ProfileApi profileApi;

    private PaymentSheet paymentSheet;
    private Subscription addCardSubscription;
    private Toolbar toolbar;
    private View addCreditCardButton;

    public static void start(Context context, String name, String surname) {
        final Intent intent = new Intent(context, AddCreditCardActivity.class);
        // Keep the existing navigation contract; names are no longer sent to the API.
        intent.putExtra(USER_NAME, name);
        intent.putExtra(USER_SURNAME, surname);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DaggerProfileComponent.builder().applicationComponent(App.component).build().inject(this);

        ActivityAddCardBinding binding = ActivityAddCardBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        toolbar = binding.toolbar.toolbarWhiteArrow;
        addCreditCardButton = binding.addCreditCardButton;
        setSupportActionBar(toolbar);

        paymentSheet = new PaymentSheet(this, this::onPaymentSheetResult);
        addCreditCardButton.setOnClickListener(v -> createSetupIntent());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Rx.safeUnsubscribe(addCardSubscription);
    }

    private void createSetupIntent() {
        addCardSubscription = profileApi.createSetupIntent()
                .compose(Rx.applySchedulers())
                .compose(ProgressDialog.create(this))
                .subscribe(this::presentSetupIntent,
                        throwable -> ApiErrorDialogHelper.show(this, throwable));
    }

    private void presentSetupIntent(StripeSetupIntentModel model) {
        if (model == null || model.customerId == null ||
                model.getClientSecret() == null || model.getEphemeralKey() == null) {
            Toast.makeText(this, R.string.default_error_message, Toast.LENGTH_LONG).show();
            return;
        }

        PaymentSheet.CustomerConfiguration customer =
                new PaymentSheet.CustomerConfiguration(model.customerId, model.getEphemeralKey());
        PaymentSheet.Configuration configuration =
                new PaymentSheet.Configuration(getString(R.string.app_name), customer);

        paymentSheet.presentWithSetupIntent(model.getClientSecret(), configuration);
    }

    private void onPaymentSheetResult(PaymentSheetResult result) {
        if (result instanceof PaymentSheetResult.Completed) {
            Toast.makeText(this, R.string.credit_card_added_successfully, Toast.LENGTH_LONG).show();
            finish();
        } else if (result instanceof PaymentSheetResult.Failed) {
            ApiErrorDialogHelper.show(this, ((PaymentSheetResult.Failed) result).getError());
        } else if (result instanceof PaymentSheetResult.Canceled) {
            Toast.makeText(this, R.string.payment_canceled, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
        }
        return super.onOptionsItemSelected(item);
    }
}

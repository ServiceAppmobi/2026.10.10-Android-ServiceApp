package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.app.Activity;
import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import android.widget.Toast;

/**
 * Promotion PIX is intentionally unavailable until the deployed WebService
 * exposes a supported promotion PIX endpoint. Promotion checkout currently
 * uses the existing Stripe PaymentSheet flow.
 */
public class PromotionPixActivity extends AppCompatActivity {
    public static final int REQUEST_CODE = 7304;

    public static void startForResult(Activity activity, String campaignId,
                                      String payerName, String payerEmail, String taxId) {
        activity.startActivityForResult(
                new android.content.Intent(activity, PromotionPixActivity.class),
                REQUEST_CODE
        );
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this,
                "PIX dla promocji nie jest obecnie obsługiwany. Użyj płatności kartą.",
                Toast.LENGTH_LONG).show();
        setResult(Activity.RESULT_CANCELED);
        finish();
    }
}

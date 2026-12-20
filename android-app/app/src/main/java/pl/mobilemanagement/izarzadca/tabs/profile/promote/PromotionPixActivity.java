package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.gson.JsonObject;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.api.PromotionApi;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Subscription;

public class PromotionPixActivity extends AppCompatActivity {
    public static final int REQUEST_CODE = 7304;
    private static final String EXTRA_CAMPAIGN = "promotion_campaign_id";
    private static final String EXTRA_NAME = "payer_name";
    private static final String EXTRA_EMAIL = "payer_email";
    private static final String EXTRA_TAX = "payer_tax_id";
    private static final long POLL_INTERVAL_MS = 5000L;

    @Inject PromotionApi promotionApi;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String campaignId;
    private String pixCode;
    private EditText nameInput;
    private EditText emailInput;
    private EditText taxInput;
    private TextView statusView;
    private ImageView qrImage;
    private Button generateButton;
    private Subscription createSubscription;
    private Subscription verifySubscription;
    private boolean verifying;
    private boolean completed;

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (!completed && !isFinishing() && !isDestroyed() && !pixCodeIsEmpty()) {
                verifyPayment();
                handler.postDelayed(this, POLL_INTERVAL_MS);
            }
        }
    };

    public static void startForResult(Activity activity, String campaignId,
                                      String payerName, String payerEmail, String taxId) {
        Intent intent = new Intent(activity, PromotionPixActivity.class);
        intent.putExtra(EXTRA_CAMPAIGN, campaignId);
        intent.putExtra(EXTRA_NAME, payerName);
        intent.putExtra(EXTRA_EMAIL, payerEmail);
        intent.putExtra(EXTRA_TAX, taxId);
        activity.startActivityForResult(intent, REQUEST_CODE);
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.component.inject(this);
        campaignId = getIntent().getStringExtra(EXTRA_CAMPAIGN);
        buildScreen();
        nameInput.setText(getIntent().getStringExtra(EXTRA_NAME));
        emailInput.setText(getIntent().getStringExtra(EXTRA_EMAIL));
        taxInput.setText(getIntent().getStringExtra(EXTRA_TAX));
    }

    private void buildScreen() {
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Płatność promocji przez PIX");
        title.setTextSize(22);
        root.addView(title);

        nameInput = field("Imię i nazwisko płatnika");
        emailInput = field("Adres e-mail");
        taxInput = field("CPF / CNPJ");
        root.addView(nameInput);
        root.addView(emailInput);
        root.addView(taxInput);

        generateButton = new Button(this);
        generateButton.setText("Wygeneruj kod PIX");
        generateButton.setOnClickListener(v -> createPix());
        root.addView(generateButton);

        qrImage = new ImageView(this);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(
                (int) (240 * getResources().getDisplayMetrics().density),
                (int) (240 * getResources().getDisplayMetrics().density));
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(qrImage, qrParams);

        statusView = new TextView(this);
        statusView.setText("Wprowadź dane płatnika, aby wygenerować kod.");
        root.addView(statusView);

        Button copyButton = new Button(this);
        copyButton.setText("Kopiuj kod PIX");
        copyButton.setOnClickListener(v -> copyPixCode());
        root.addView(copyButton);

        Button cancelButton = new Button(this);
        cancelButton.setText("Anuluj");
        cancelButton.setOnClickListener(v -> cancelAndClose());
        root.addView(cancelButton);

        setContentView(root);
    }

    private EditText field(String hint) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setHint(hint);
        return edit;
    }

    private void createPix() {
        String name = nameInput.getText().toString().trim();
        String email = emailInput.getText().toString().trim();
        String taxId = taxInput.getText().toString().replaceAll("[^0-9]", "");
        if (name.isEmpty() || !email.contains("@") || !isValidBrazilianTaxId(taxId)) {
            statusView.setText("Informe nome, e-mail válido e CPF/CNPJ válido.");
            return;
        }
        if (campaignId == null || campaignId.isEmpty()) {
            statusView.setText(getString(R.string.promotion_error_generic));
            return;
        }

        JsonObject request = new JsonObject();
        request.addProperty("campaignId", campaignId);
        request.addProperty("payerName", name);
        request.addProperty("payerEmail", email);
        request.addProperty("taxId", taxId);

        generateButton.setEnabled(false);
        createSubscription = promotionApi.createPromotionPix(request)
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    String initialStatus = stringValue(json, "status").toLowerCase();
                    if (initialStatus.equals("paid") || initialStatus.equals("succeeded")) {
                        verifyPayment();
                        return;
                    }
                    pixCode = stringValue(json, "pixCode");
                    if (pixCode.isEmpty()) {
                        generateButton.setEnabled(true);
                        statusView.setText(getString(R.string.promotion_error_generic));
                        return;
                    }
                    renderQr();
                    statusView.setText("Aguardando pagamento PIX…");
                    handler.removeCallbacks(pollRunnable);
                    handler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
                }, error -> {
                    generateButton.setEnabled(true);
                    statusView.setText(getString(R.string.promotion_error_generic));
                });
    }

    private void renderQr() {
        try {
            BitMatrix matrix = new MultiFormatWriter().encode(pixCode, BarcodeFormat.QR_CODE, 640, 640);
            Bitmap bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 640; x++) {
                for (int y = 0; y < 640; y++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            qrImage.setImageBitmap(bitmap);
        } catch (Exception error) {
            statusView.setText(getString(R.string.promotion_error_generic));
        }
    }

    private void copyPixCode() {
        if (pixCodeIsEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("PIX", pixCode));
        Toast.makeText(this, "Kod PIX skopiowany", Toast.LENGTH_SHORT).show();
    }

    private void verifyPayment() {
        if (verifying || completed || campaignId == null || campaignId.isEmpty()) return;
        verifying = true;
        verifySubscription = promotionApi.verifyPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(json -> {
                    verifying = false;
                    String status = stringValue(json, "status").toLowerCase();
                    boolean paid = boolValue(json, "paid") || boolValue(json, "accepted")
                            || status.equals("paid") || status.equals("succeeded")
                            || status.equals("active") || status.equals("accepted")
                            || status.equals("completed") || status.isEmpty();
                    if (paid) {
                        completed = true;
                        handler.removeCallbacks(pollRunnable);
                        setResult(Activity.RESULT_OK);
                        finish();
                    }
                }, error -> verifying = false);
    }

    private void cancelAndClose() {
        handler.removeCallbacks(pollRunnable);
        if (campaignId != null && !campaignId.isEmpty()) {
            promotionApi.cancelPromotionCampaign(campaignId)
                    .compose(Rx.applySchedulers())
                    .subscribe(json -> finish(), error -> finish());
        } else {
            finish();
        }
    }

    private boolean isValidBrazilianTaxId(String digits) {
        if (digits.length() == 11) return isValidCpf(digits);
        if (digits.length() == 14) return isValidCnpj(digits);
        return false;
    }

    private boolean allSame(String value) {
        if (value.isEmpty()) return true;
        char first = value.charAt(0);
        for (int i = 1; i < value.length(); i++) if (value.charAt(i) != first) return false;
        return true;
    }

    private boolean isValidCpf(String value) {
        if (allSame(value)) return false;
        int sum = 0;
        for (int i = 0; i < 9; i++) sum += (value.charAt(i) - '0') * (10 - i);
        int digit = 11 - (sum % 11);
        if (digit >= 10) digit = 0;
        if (digit != value.charAt(9) - '0') return false;
        sum = 0;
        for (int i = 0; i < 10; i++) sum += (value.charAt(i) - '0') * (11 - i);
        digit = 11 - (sum % 11);
        if (digit >= 10) digit = 0;
        return digit == value.charAt(10) - '0';
    }

    private boolean isValidCnpj(String value) {
        if (allSame(value)) return false;
        int[] firstWeights = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] secondWeights = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (value.charAt(i) - '0') * firstWeights[i];
        int digit = sum % 11 < 2 ? 0 : 11 - (sum % 11);
        if (digit != value.charAt(12) - '0') return false;
        sum = 0;
        for (int i = 0; i < 13; i++) sum += (value.charAt(i) - '0') * secondWeights[i];
        digit = sum % 11 < 2 ? 0 : 11 - (sum % 11);
        return digit == value.charAt(13) - '0';
    }

    private boolean pixCodeIsEmpty() {
        return pixCode == null || pixCode.trim().isEmpty();
    }

    private String stringValue(JsonObject json, String... keys) {
        for (String key : keys) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
                try { return json.get(key).getAsString(); } catch (Exception ignored) { }
            }
        }
        return "";
    }

    private boolean boolValue(JsonObject json, String key) {
        try { return json.has(key) && json.get(key).getAsBoolean(); }
        catch (Exception ignored) { return false; }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(pollRunnable);
        Rx.safeUnsubscribe(createSubscription, verifySubscription);
        super.onDestroy();
    }
}

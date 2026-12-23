package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.gson.JsonObject;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.QRCodeWriter;

import javax.inject.Inject;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.profile.promote.api.PromotionApi;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import rx.Subscription;

public class PromotionPixActivity extends AppCompatActivity {
    public static final int REQUEST_CODE = 7304;
    private static final String EXTRA_CAMPAIGN_ID = "promotion_campaign_id";

    @Inject PromotionApi promotionApi;

    private String campaignId;
    private String pixCode;
    private int verifyAttempts;
    private Subscription createSubscription;
    private Subscription verifySubscription;
    private Subscription cancelSubscription;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AlertDialog pixDialog;
    private final Runnable verifyRunnable = () -> verifyPayment();

    public static void startForResult(Activity activity, String campaignId) {
        android.content.Intent intent = new android.content.Intent(activity, PromotionPixActivity.class);
        intent.putExtra(EXTRA_CAMPAIGN_ID, campaignId);
        activity.startActivityForResult(intent, REQUEST_CODE);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.component.inject(this);
        campaignId = getIntent().getStringExtra(EXTRA_CAMPAIGN_ID);
        if (campaignId == null || campaignId.trim().isEmpty()) {
            finishWithResult(Activity.RESULT_CANCELED);
            return;
        }
        showPayerDetailsForm();
    }

    private void showPayerDetailsForm() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        form.setPadding(padding, padding, padding, padding);

        EditText name = field("Nome completo", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        EditText email = field("E-mail", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText taxId = field("CPF/CNPJ (somente números)", InputType.TYPE_CLASS_NUMBER);
        form.addView(name);
        form.addView(email);
        form.addView(taxId);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Pagar promoção com PIX")
                .setMessage("Informe os dados do pagador para gerar o QR Code PIX.")
                .setView(form)
                .setPositiveButton("Gerar QR Code", null)
                .setNegativeButton("Cancelar", (d, w) -> cancelCampaign())
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String payerName = name.getText().toString().trim();
            String payerEmail = email.getText().toString().trim();
            String digits = taxId.getText().toString().replaceAll("[^0-9]", "");
            if (payerName.length() < 2 || !payerEmail.contains("@") ||
                    !(digits.length() == 11 || digits.length() == 14)) {
                Toast.makeText(this, "Verifique nome, e-mail e CPF/CNPJ.", Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            createPix(payerName, payerEmail, digits);
        }));
        dialog.setCancelable(false);
        dialog.show();
    }

    private EditText field(String hint, int inputType) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return edit;
    }

    private void createPix(String payerName, String payerEmail, String taxId) {
        JsonObject request = new JsonObject();
        request.addProperty("campaignId", campaignId);
        request.addProperty("payerName", payerName);
        request.addProperty("payerEmail", payerEmail);
        request.addProperty("taxId", taxId);

        createSubscription = promotionApi.createPromotionPix(request)
                .compose(Rx.applySchedulers())
                .subscribe(response -> {
                    pixCode = stringValue(response, "pixCode", "copyPaste", "brCode");
                    if (pixCode == null || pixCode.isEmpty()) {
                        Toast.makeText(this, "O servidor não retornou o código PIX.", Toast.LENGTH_LONG).show();
                        cancelCampaign();
                        return;
                    }
                    showPixCode(response);
                }, error -> {
                    Toast.makeText(this, "Não foi possível gerar o PIX. Verifique os dados e tente novamente.", Toast.LENGTH_LONG).show();
                    cancelCampaign();
                });
    }

    private void showPixCode(JsonObject response) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(18);
        content.setPadding(padding, padding, padding, padding);
        scroll.addView(content);

        ImageView qr = new ImageView(this);
        qr.setAdjustViewBounds(true);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        try {
            qr.setImageBitmap(createQrBitmap(pixCode, 640));
        } catch (WriterException error) {
            Toast.makeText(this, "Não foi possível gerar o QR Code.", Toast.LENGTH_LONG).show();
            cancelCampaign();
            return;
        }
        content.addView(qr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(260)));

        TextView instructions = new TextView(this);
        instructions.setText("Escaneie o QR Code no aplicativo do seu banco ou copie o código PIX abaixo. Aguardando confirmação automática do pagamento.");
        instructions.setPadding(0, dp(12), 0, dp(12));
        content.addView(instructions);

        TextView code = new TextView(this);
        code.setText(pixCode);
        code.setTextIsSelectable(true);
        code.setPadding(dp(10), dp(10), dp(10), dp(10));
        content.addView(code);

        Button copy = new Button(this);
        copy.setText("Copiar código PIX");
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("PIX", pixCode));
                Toast.makeText(this, "Código PIX copiado.", Toast.LENGTH_SHORT).show();
            }
        });
        content.addView(copy);

        pixDialog = new AlertDialog.Builder(this)
                .setTitle("Pagamento PIX")
                .setView(scroll)
                .setNegativeButton("Cancelar pagamento", (d, w) -> cancelCampaign())
                .create();
        pixDialog.setCancelable(false);
        pixDialog.show();
        verifyAttempts = 0;
        handler.postDelayed(verifyRunnable, 5000L);
    }

    private Bitmap createQrBitmap(String value, int size) throws WriterException {
        var matrix = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            }
        }
        return bitmap;
    }

    private void verifyPayment() {
        if (isFinishing() || campaignId == null || campaignId.isEmpty()) return;
        if (verifyAttempts++ >= 60) {
            Toast.makeText(this, "Ainda aguardamos a confirmação. O pagamento pode ser verificado novamente mais tarde.", Toast.LENGTH_LONG).show();
            return;
        }
        verifySubscription = promotionApi.verifyPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    if (boolValue(result, "paid", false) ||
                            "paid".equalsIgnoreCase(stringValue(result, "status"))) {
                        handler.removeCallbacks(verifyRunnable);
                        if (pixDialog != null && pixDialog.isShowing()) pixDialog.dismiss();
                        Toast.makeText(this, "PIX confirmado. Promoção enviada para os destinatários.", Toast.LENGTH_LONG).show();
                        finishWithResult(Activity.RESULT_OK);
                    } else {
                        handler.postDelayed(verifyRunnable, 5000L);
                    }
                }, error -> handler.postDelayed(verifyRunnable, 5000L));
    }

    private void cancelCampaign() {
        handler.removeCallbacks(verifyRunnable);
        if (campaignId == null || campaignId.isEmpty()) {
            finishWithResult(Activity.RESULT_CANCELED);
            return;
        }
        cancelSubscription = promotionApi.cancelPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(result -> finishWithResult(Activity.RESULT_CANCELED),
                        error -> verifyAfterCancelFailure());
    }

    private void verifyAfterCancelFailure() {
        verifySubscription = promotionApi.verifyPromotionCampaign(campaignId)
                .compose(Rx.applySchedulers())
                .subscribe(result -> {
                    if (boolValue(result, "paid", false) ||
                            "paid".equalsIgnoreCase(stringValue(result, "status"))) {
                        finishWithResult(Activity.RESULT_OK);
                    } else {
                        finishWithResult(Activity.RESULT_CANCELED);
                    }
                }, error -> finishWithResult(Activity.RESULT_CANCELED));
    }

    private String stringValue(JsonObject json, String... keys) {
        if (json == null) return "";
        for (String key : keys) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
                try { return json.get(key).getAsString(); } catch (Exception ignored) { }
            }
        }
        return "";
    }

    private boolean boolValue(JsonObject json, String key, boolean fallback) {
        return json != null && json.has(key) && !json.get(key).isJsonNull()
                ? json.get(key).getAsBoolean() : fallback;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void finishWithResult(int result) {
        setResult(result);
        finish();
    }

    @Override
    public void onBackPressed() {
        cancelCampaign();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (pixDialog != null && pixDialog.isShowing()) pixDialog.dismiss();
        Rx.safeUnsubscribe(createSubscription, verifySubscription, cancelSubscription);
        super.onDestroy();
    }
}

package pl.mobilemanagement.izarzadca.common.invite;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/** User-controlled WhatsApp share prompt; sharing is external and no contacts are uploaded. */
public final class WhatsAppInvitePromptActivity extends AppCompatActivity {
    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(24), dp(32), dp(24), dp(24));
        root.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText(getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_title));
        title.setTextColor(Color.rgb(18, 48, 91));
        title.setTextSize(23);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title, params(-1, -2));

        TextView body = new TextView(this);
        body.setText(getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_body));
        body.setTextColor(Color.rgb(75, 85, 99));
        body.setTextSize(15);
        body.setGravity(Gravity.CENTER);
        body.setPadding(0, dp(18), 0, dp(26));
        root.addView(body, params(-1, -2));

        Button share = new Button(this);
        share.setText(getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_action));
        share.setAllCaps(false);
        share.setOnClickListener(v -> share());
        root.addView(share, params(-1, dp(52)));

        Button later = new Button(this);
        later.setText(getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_not_now));
        later.setAllCaps(false);
        later.setOnClickListener(v -> {
            WhatsAppInviteCampaign.onDeclined(this);
            finish();
        });
        root.addView(later, params(-1, dp(48)));
        setContentView(root);
    }

    @Override public void onBackPressed() {
        WhatsAppInviteCampaign.onDeclined(this);
        super.onBackPressed();
    }

    private void share() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_message));
        String target = null;
        if (isInstalled("com.whatsapp")) target = "com.whatsapp";
        else if (isInstalled("com.whatsapp.w4b")) target = "com.whatsapp.w4b";
        try {
            if (target != null) {
                send.setPackage(target);
                startActivity(send);
            } else {
                startActivity(Intent.createChooser(send,
                        getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_action)));
            }
            WhatsAppInviteCampaign.onSent(this);
            finish();
        } catch (Exception error) {
            Toast.makeText(this, getString(pl.mobilemanagement.izarzadca.R.string.whatsapp_invite_share_error),
                    Toast.LENGTH_LONG).show();
        }
    }

    private boolean isInstalled(String packageName) {
        try {
            getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

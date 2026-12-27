package pl.mobilemanagement.izarzadca.common.invite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores the pending local invite reminder after Android restarts. */
public final class WhatsAppInviteBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            WhatsAppInviteCampaign.onBootCompleted(context);
        }
    }
}

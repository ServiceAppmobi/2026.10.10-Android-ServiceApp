package pl.mobilemanagement.izarzadca.common.invite;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import pl.mobilemanagement.izarzadca.MyFirebaseMessagingService;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.MainActivity;

/** Delivers the scheduled local WhatsApp invitation prompt. */
public final class WhatsAppInviteReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "serviceapp_social_invites";
    private static final int NOTIFICATION_ID = 9032;

    @Override public void onReceive(Context context, Intent ignored) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return;
        createChannel(context);
        Intent open = new Intent(context, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE, "WhatsAppInvite");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent tap = PendingIntent.getActivity(context, NOTIFICATION_ID, open, flags);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.whatsapp_invite_title))
                .setContentText(context.getString(R.string.whatsapp_invite_body))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(context.getString(R.string.whatsapp_invite_body)))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification.build());
    }

    private void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.whatsapp_invite_channel), NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.whatsapp_invite_body));
        manager.createNotificationChannel(channel);
    }
}

package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.start_screen.SplashScreenActivity;

/** Day-of-visit wakeup: remind the provider to reopen ServiceApp and reconcile arrival tracking. */
public final class ArrivalWakeupReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "arrival_reminders";

    @Override public void onReceive(Context context, Intent intent) {
        if (!ArrivalGeofenceManager.hasCurrentConsent(context)) return;
        String orderId = intent == null ? "" : intent.getStringExtra("orderId");
        createChannel(context);
        if (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED) {
            Intent open = new Intent(context, SplashScreenActivity.class);
            open.putExtra("type", "arrival_resume");
            open.putExtra("orderId", orderId == null ? "" : orderId);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent tap = android.app.PendingIntent.getActivity(
                    context, 7403, open,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT |
                            (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0));
            NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(context.getString(R.string.notif_arrival_wakeup_body))
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);
            try {
                NotificationManagerCompat.from(context).notify(7403, notification.build());
            } catch (SecurityException ignored) {
                // Permission can be revoked between the permission check and notify().
            }
        }
        ArrivalGeofenceManager.start(context.getApplicationContext());
    }

    private static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, context.getString(R.string.notif_channel_arrival), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.notif_arrival_wakeup_body));
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }
}

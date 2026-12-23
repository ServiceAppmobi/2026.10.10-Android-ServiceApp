package pl.mobilemanagement.izarzadca.common.notification;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import pl.mobilemanagement.izarzadca.MyFirebaseMessagingService;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.start_screen.SplashScreenActivity;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

/** Local WhatsApp invitation campaign matching the iOS cadence and persisted state. */
public final class WhatsAppInviteCampaign extends BroadcastReceiver {
    private static final String PREFS = "serviceapp_whatsapp_invite_campaign";
    private static final String DUE = "due_at";
    private static final String ROUNDS = "rounds";
    private static final String SENT = "sent_ever";
    private static final String FINISHED = "finished";
    private static final String ACTION = "pl.serviceapp.WHATSAPP_INVITE_DUE";
    private static final int REQUEST_CODE = 7415;
    private static final int NOTIFICATION_ID = 7415;
    private static final long FIRST_DELAY_MS = TimeUnit.MINUTES.toMillis(3);
    private static final long SENT_INTERVAL_MS = TimeUnit.DAYS.toMillis(150);
    private static final int SENT_MAX_ROUNDS = 6;
    private static final int DECLINED_MAX_ROUNDS = 24;

    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent == null ? null : intent.getAction())) {
            reschedule(context);
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String token = context.getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE).getString("token", null);
        if (token == null || token.trim().isEmpty() || "null".equalsIgnoreCase(token.trim()) || prefs.getBoolean(FINISHED, false)) return;
        MyFirebaseMessagingService.createNotificationChannel(context);
        Intent open = new Intent(context, SplashScreenActivity.class)
                .putExtra("type", "whatsappinvite")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, REQUEST_CODE + 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, "serviceapp_social")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(NotificationTextSanitizer.withoutBrand(context.getString(R.string.whatsapp_invite_title)))
                .setContentText(NotificationTextSanitizer.withoutBrand(context.getString(R.string.whatsapp_invite_body)))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification.build());
        } catch (SecurityException ignored) {
            // Android 13+ notifications may be disabled; campaign state remains due for the next app session.
        }
    }

    public static void onSessionStart(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String token = context.getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE).getString("token", null);
        if (token == null || token.trim().isEmpty() || "null".equalsIgnoreCase(token.trim())) {
            cancelAlarm(context);
            return;
        }
        if (prefs.getBoolean(FINISHED, false)) return;
        long due = prefs.getLong(DUE, 0L);
        if (due <= 0L) {
            due = System.currentTimeMillis() + FIRST_DELAY_MS;
            prefs.edit().putLong(DUE, due).apply();
        }
        schedule(context, due);
    }

    public static void onSent(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int rounds = prefs.getInt(ROUNDS, 0) + 1;
        if (rounds >= SENT_MAX_ROUNDS) {
            prefs.edit().putInt(ROUNDS, rounds).putBoolean(SENT, true).putBoolean(FINISHED, true).putLong(DUE, 0L).apply();
            cancelAlarm(context);
            return;
        }
        long due = System.currentTimeMillis() + SENT_INTERVAL_MS;
        prefs.edit().putInt(ROUNDS, rounds).putBoolean(SENT, true).putLong(DUE, due).apply();
        schedule(context, due);
    }

    public static void onDeclined(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int rounds = prefs.getInt(ROUNDS, 0) + 1;
        int limit = prefs.getBoolean(SENT, false) ? SENT_MAX_ROUNDS : DECLINED_MAX_ROUNDS;
        if (rounds >= limit) {
            prefs.edit().putInt(ROUNDS, rounds).putBoolean(FINISHED, true).putLong(DUE, 0L).apply();
            cancelAlarm(context);
            return;
        }
        Calendar next = Calendar.getInstance();
        next.add(Calendar.MONTH, 2);
        long due = next.getTimeInMillis();
        prefs.edit().putInt(ROUNDS, rounds).putLong(DUE, due).apply();
        schedule(context, due);
    }

    public static void cancelForLogout(Context context) {
        cancelAlarm(context);
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    }

    public static void showPrompt(Activity activity) {
        new android.app.AlertDialog.Builder(activity)
                .setTitle(NotificationTextSanitizer.withoutBrand(activity.getString(R.string.whatsapp_invite_title)))
                .setMessage(NotificationTextSanitizer.withoutBrand(activity.getString(R.string.whatsapp_invite_body)))
                .setPositiveButton(R.string.notif_whatsapp_invite_action, (dialog, which) -> shareViaWhatsApp(activity))
                .setNegativeButton(R.string.notif_prompt_later, (dialog, which) -> onDeclined(activity))
                .show();
    }

    private static void shareViaWhatsApp(Activity activity) {
        String message = activity.getString(R.string.whatsapp_invite_message);
        Uri uri = Uri.parse("whatsapp://send?text=" + Uri.encode(message));
        Intent whatsapp = new Intent(Intent.ACTION_VIEW, uri);
        whatsapp.setPackage("com.whatsapp");
        try {
            activity.startActivity(whatsapp);
            onSent(activity);
            return;
        } catch (Exception notInstalled) {
            Intent business = new Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp-smb://send?text=" + Uri.encode(message)));
            business.setPackage("com.whatsapp.w4b");
            try {
                activity.startActivity(business);
                onSent(activity);
                return;
            } catch (Exception businessNotInstalled) {
                // Continue with the system share sheet when neither WhatsApp app is installed.
            }
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message);
            try {
                activity.startActivity(Intent.createChooser(share, NotificationTextSanitizer.withoutBrand(activity.getString(R.string.notif_whatsapp_title))));
                onSent(activity);
            } catch (Exception unavailable) {
                new android.app.AlertDialog.Builder(activity)
                        .setMessage(R.string.whatsapp_invite_unavailable)
                        .setPositiveButton(android.R.string.ok, null).show();
            }
        }
    }

    private static void schedule(Context context, long dueAt) {
        Intent alarm = new Intent(context, WhatsAppInviteCampaign.class).setAction(ACTION);
        PendingIntent pending = PendingIntent.getBroadcast(context, REQUEST_CODE, alarm,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        long trigger = Math.max(System.currentTimeMillis() + 10_000L, dueAt);
        if (Build.VERSION.SDK_INT >= 23) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
        else manager.set(AlarmManager.RTC_WAKEUP, trigger, pending);
    }

    private static void reschedule(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long due = prefs.getLong(DUE, 0L);
        if (!prefs.getBoolean(FINISHED, false) && due > 0L) schedule(context, Math.max(System.currentTimeMillis() + 10_000L, due));
    }

    private static void cancelAlarm(Context context) {
        Intent alarm = new Intent(context, WhatsAppInviteCampaign.class).setAction(ACTION);
        PendingIntent pending = PendingIntent.getBroadcast(context, REQUEST_CODE, alarm,
                PendingIntent.FLAG_NO_CREATE | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        if (pending == null) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager != null) manager.cancel(pending);
        pending.cancel();
    }
}

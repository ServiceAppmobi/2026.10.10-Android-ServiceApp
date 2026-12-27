package pl.mobilemanagement.izarzadca.common.invite;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationManagerCompat;

import java.util.Calendar;

/** Local-only WhatsApp invitation reminder campaign, matching the iOS cadence. */
public final class WhatsAppInviteCampaign {
    private static final String PREFS = "whatsapp_invite_campaign";
    private static final String DUE_AT = "due_at";
    private static final String ROUNDS = "rounds";
    private static final String SENT_EVER = "sent_ever";
    private static final String FINISHED = "finished";
    private static final String AUTHENTICATED = "authenticated";
    private static final int REQUEST_CODE = 9031;
    private static final long FIRST_DELAY_MS = 3 * 60 * 1000L;
    private static final long SENT_INTERVAL_MS = 150L * 24L * 60L * 60L * 1000L;
    private static final int SENT_MAX_ROUNDS = 6;
    private static final int DECLINED_MAX_ROUNDS = 24;

    private WhatsAppInviteCampaign() {}

    public static void onSessionStart(Context context, boolean authenticated) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(AUTHENTICATED, authenticated).apply();
        if (!authenticated) {
            cancelAlarm(app);
            return;
        }
        // Do not schedule reminders until Android notification permission is available.
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return;
        if (prefs.getBoolean(FINISHED, false)) return;
        long dueAt = prefs.getLong(DUE_AT, 0L);
        if (dueAt <= 0L) {
            dueAt = System.currentTimeMillis() + FIRST_DELAY_MS;
            prefs.edit().putLong(DUE_AT, dueAt).apply();
        }
        schedule(app, dueAt);
    }

    public static void onBootCompleted(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(AUTHENTICATED, false) || prefs.getBoolean(FINISHED, false)) return;
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return;
        long dueAt = prefs.getLong(DUE_AT, 0L);
        if (dueAt > 0L) schedule(app, dueAt);
    }

    public static void onSent(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int rounds = prefs.getInt(ROUNDS, 0) + 1;
        SharedPreferences.Editor edit = prefs.edit()
                .putBoolean(SENT_EVER, true)
                .putInt(ROUNDS, rounds);
        if (rounds >= SENT_MAX_ROUNDS) {
            edit.putBoolean(FINISHED, true).putLong(DUE_AT, 0L).apply();
            cancelAlarm(app);
            return;
        }
        long dueAt = System.currentTimeMillis() + SENT_INTERVAL_MS;
        edit.putLong(DUE_AT, dueAt).apply();
        schedule(app, dueAt);
    }

    public static void onDeclined(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int rounds = prefs.getInt(ROUNDS, 0) + 1;
        int maxRounds = prefs.getBoolean(SENT_EVER, false) ? SENT_MAX_ROUNDS : DECLINED_MAX_ROUNDS;
        SharedPreferences.Editor edit = prefs.edit().putInt(ROUNDS, rounds);
        if (rounds >= maxRounds) {
            edit.putBoolean(FINISHED, true).putLong(DUE_AT, 0L).apply();
            cancelAlarm(app);
            return;
        }
        Calendar next = Calendar.getInstance();
        next.add(Calendar.MONTH, 2);
        long dueAt = next.getTimeInMillis();
        edit.putLong(DUE_AT, dueAt).apply();
        schedule(app, dueAt);
    }

    static void schedule(Context context, long dueAt) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        PendingIntent pending = alarmPendingIntent(context);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(System.currentTimeMillis() + 1000L, dueAt), pending);
        } else {
            manager.set(AlarmManager.RTC_WAKEUP, Math.max(System.currentTimeMillis() + 1000L, dueAt), pending);
        }
    }

    public static void cancelAlarm(Context context) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager != null) manager.cancel(alarmPendingIntent(context));
        NotificationManagerCompat.from(context).cancel(9032);
    }

    private static PendingIntent alarmPendingIntent(Context context) {
        Intent intent = new Intent(context, WhatsAppInviteReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);
    }
}

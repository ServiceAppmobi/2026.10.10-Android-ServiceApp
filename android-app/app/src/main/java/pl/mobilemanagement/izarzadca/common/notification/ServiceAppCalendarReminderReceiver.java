package pl.mobilemanagement.izarzadca.common.notification;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

import pl.mobilemanagement.izarzadca.MyFirebaseMessagingService;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.MainActivity;

/**
 * Local visit reminders matching the iOS calendar reminders:
 * one hour before the appointment and again at the visit start.
 * Alarms are persisted and restored after device reboot.
 */
public class ServiceAppCalendarReminderReceiver extends BroadcastReceiver {

    private static final String ACTION_REMINDER = "pl.mobilemanagement.izarzadca.CALENDAR_REMINDER";
    private static final String ACTION_BOOT = "android.intent.action.BOOT_COMPLETED";
    private static final String PREFS = "serviceapp_calendar_reminders";
    private static final String IDS = "scheduled_event_ids";
    private static final String CHANNEL = "serviceapp_calendar";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        if (ACTION_BOOT.equals(intent.getAction())) {
            rescheduleAll(context);
            return;
        }
        if (!ACTION_REMINDER.equals(intent.getAction())) return;

        String title = intent.getStringExtra("reminder_title");
        String body = intent.getStringExtra("reminder_body");
        String orderId = intent.getStringExtra("reminder_order_id");
        String stage = intent.getStringExtra("reminder_stage");
        int id = notificationId(orderId, stage);

        Intent tap = new Intent(context, MainActivity.class);
        tap.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        tap.putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE, "calendar_reminder");
        tap.putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_ID, id);
        tap.putExtra(MyFirebaseMessagingService.EXTRA_TITLE, context.getString(R.string.notif_calendar_title));
        tap.putExtra(MyFirebaseMessagingService.EXTRA_BODY, body);
        java.util.HashMap<String, String> payload = new java.util.HashMap<>();
        payload.put("type", "calendar_reminder");
        payload.put("orderId", orderId == null ? "" : orderId);
        payload.put("title", context.getString(R.string.notif_calendar_title));
        payload.put("body", body == null ? "" : body);
        tap.putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_PAYLOAD, payload);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(context, id, tap, flags);

        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(NotificationTextSanitizer.withoutBrand(context.getString(R.string.notif_calendar_title)))
                .setContentText(NotificationTextSanitizer.withoutBrand(body))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setColor(ContextCompat.getColor(context, R.color.main))
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setOnlyAlertOnce(false);
        try {
            NotificationManagerCompat.from(context).notify(id, notification.build());
        } catch (SecurityException ignored) {
            // Notification permission has not been granted on Android 13+.
        }

        Intent foreground = new Intent(MyFirebaseMessagingService.ACTION_IN_APP_NOTIFICATION)
                .setPackage(context.getPackageName())
                .putExtra(MyFirebaseMessagingService.EXTRA_TITLE, context.getString(R.string.notif_calendar_title))
                .putExtra(MyFirebaseMessagingService.EXTRA_BODY, body)
                .putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE, "calendar_reminder")
                .putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_ID, id)
                .putExtra(MyFirebaseMessagingService.EXTRA_NOTIFICATION_PAYLOAD, payload);
        context.sendBroadcast(foreground);

        if ("start".equals(stage)) removeSavedEvent(context, orderId);
    }

    public static void schedule(Context context, String title, String notes, long startMillis, String orderId) {
        if (startMillis <= System.currentTimeMillis()) return;
        String stableId = (orderId == null || orderId.trim().isEmpty()) ? String.valueOf(startMillis) : orderId;
        JSONObject event = new JSONObject();
        try {
            event.put("title", title == null ? "" : title);
            event.put("notes", notes == null ? "" : notes);
            event.put("start", startMillis);
        } catch (Exception ignored) {
            return;
        }
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> ids = new HashSet<>(prefs.getStringSet(IDS, new HashSet<>()));
        ids.add(stableId);
        prefs.edit().putString("event_" + stableId, event.toString()).putStringSet(IDS, ids).apply();
        scheduleOne(context, stableId, title, notes, startMillis - 60L * 60L * 1000L, "1h");
        scheduleOne(context, stableId, title, notes, startMillis, "start");
    }

    private static void scheduleOne(Context context, String orderId, String title, String notes, long at, String stage) {
        if (at <= System.currentTimeMillis()) return;
        String body;
        if ("1h".equals(stage)) {
            String detail = notes == null || notes.trim().isEmpty()
                    ? context.getString(R.string.notif_calendar_one_hour_default) : notes;
            body = context.getString(R.string.notif_calendar_one_hour_body, title == null ? "" : title, detail);
        } else {
            body = (title == null || title.trim().isEmpty()) ? context.getString(R.string.app_name) : title;
        }
        Intent alarm = new Intent(context, ServiceAppCalendarReminderReceiver.class)
                .setAction(ACTION_REMINDER)
                .setData(Uri.parse("serviceapp://calendar/" + Uri.encode(orderId) + "/" + stage))
                .putExtra("reminder_title", title)
                .putExtra("reminder_body", body)
                .putExtra("reminder_order_id", orderId)
                .putExtra("reminder_stage", stage);
        int requestCode = notificationId(orderId, stage);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, alarm, flags);
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        } else {
            manager.set(AlarmManager.RTC_WAKEUP, at, pending);
        }
    }

    public static void clearAll(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> ids = new HashSet<>(prefs.getStringSet(IDS, new HashSet<>()));
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        for (String id : ids) {
            for (String stage : new String[]{"1h", "start"}) {
                Intent alarm = new Intent(context, ServiceAppCalendarReminderReceiver.class)
                        .setAction(ACTION_REMINDER)
                        .setData(Uri.parse("serviceapp://calendar/" + Uri.encode(id) + "/" + stage));
                int requestCode = notificationId(id, stage);
                int flags = PendingIntent.FLAG_NO_CREATE;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
                PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, alarm, flags);
                if (pending != null) {
                    if (manager != null) manager.cancel(pending);
                    pending.cancel();
                }
                NotificationManagerCompat.from(context).cancel(requestCode);
            }
        }
        prefs.edit().clear().apply();
    }

    private static void rescheduleAll(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> ids = prefs.getStringSet(IDS, new HashSet<>());
        if (ids == null) return;
        for (String id : new HashSet<>(ids)) {
            String json = prefs.getString("event_" + id, null);
            if (json == null) continue;
            try {
                JSONObject event = new JSONObject(json);
                long start = event.optLong("start");
                if (start <= System.currentTimeMillis()) {
                    removeSavedEvent(context, id);
                } else {
                    schedule(context, event.optString("title"), event.optString("notes"), start, id);
                }
            } catch (Exception ignored) {
                removeSavedEvent(context, id);
            }
        }
    }

    private static void removeSavedEvent(Context context, String id) {
        if (id == null) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> ids = new HashSet<>(prefs.getStringSet(IDS, new HashSet<>()));
        ids.remove(id);
        prefs.edit().remove("event_" + id).putStringSet(IDS, ids).apply();
    }

    private static int notificationId(String orderId, String stage) {
        int value = ((orderId == null ? "" : orderId) + ":" + (stage == null ? "" : stage)).hashCode();
        return value == 0 ? 1 : value;
    }
}

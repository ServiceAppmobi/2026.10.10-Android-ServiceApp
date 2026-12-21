package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import pl.mobilemanagement.izarzadca.BuildConfig;

import androidx.core.content.ContextCompat;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingClient;
import com.google.android.gms.location.GeofencingRequest;
import com.google.android.gms.location.LocationServices;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Opt-in arrival geofences using the existing ServiceApp WebService.
 * The manager never starts tracking without a session-bound consent flag.
 */
public final class ArrivalGeofenceManager {
    public static final String PREFS = "izarzadca_preference";
    public static final String CONSENT_HASH = "arrival_consent_token_hash";
    private static final String GEOFENCE_ACTION = "pl.serviceapp.ARRIVAL_GEOFENCE";
    private static final String TAG = "ServiceAppArrival";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build();
    private static final ScheduledExecutorService RECONCILER = Executors.newSingleThreadScheduledExecutor();
    private static ScheduledFuture<?> reconcileTask;
    private static final AtomicBoolean SYNC_IN_FLIGHT = new AtomicBoolean(false);

    private ArrivalGeofenceManager() {}

    public static String token(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("token", null);
    }

    public static boolean hasCurrentConsent(Context context) {
        String token = token(context);
        if (token == null || token.isEmpty()) return false;
        String saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CONSENT_HASH, null);
        return tokenHash(token).equals(saved);
    }

    public static String fingerprint(String token) { return tokenHash(token); }

    public static void grantConsent(Context context) {
        String token = token(context);
        if (token == null || token.isEmpty()) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(CONSENT_HASH, tokenHash(token)).apply();
    }

    public static void revokeConsent(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CONSENT_HASH).apply();
        stop(context);
    }

    public static void start(Context context) {
        // A revoked consent or a permission removed in Android Settings must also
        // remove any registrations left by an earlier app session.
        if (!hasCurrentConsent(context) || !hasLocationPermissions(context)) {
            stop(context);
            return;
        }
        startPeriodicReconciliation(context.getApplicationContext());
        if (!SYNC_IN_FLIGHT.compareAndSet(false, true)) return;
        String token = token(context);
        Request request = new Request.Builder().url(BuildConfig.BASE_URL + "Provider/Arrival/Orders")
                .header("Authorization", token).get().build();
        HTTP.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                SYNC_IN_FLIGHT.set(false);
                android.util.Log.w(TAG, "Arrival orders sync failed", e);
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    android.util.Log.w(TAG, "Arrival orders API returned HTTP " + response.code());
                    response.close();
                    SYNC_IN_FLIGHT.set(false);
                    return;
                }
                try {
                    String body = response.body().string();
                    JSONArray orders;
                    try { orders = new JSONArray(body); }
                    catch (Exception notArray) { orders = new JSONObject(body).optJSONArray("orders"); }
                    if (orders == null) return;
                    List<Geofence> fences = new ArrayList<>();
                    for (int i = 0; i < orders.length(); i++) {
                        JSONObject order = orders.optJSONObject(i);
                        if (order == null || !order.optBoolean("active", order.optBoolean("Active", true))) continue;
                        String id = first(order, "id", "Id", "orderId");
                        double lat = number(order, "latitude", "Latitude", "lat", "Lat");
                        double lng = number(order, "longitude", "Longitude", "lng", "Lng");
                        if (id.isEmpty() || Math.abs(lat) > 90 || Math.abs(lng) > 180 || (lat == 0 && lng == 0)) continue;
                        long now = System.currentTimeMillis();
                        long dayStart = timestamp(order, "dayStartUtc", "DayStartUtc", now);
                        long dayEnd = timestamp(order, "dayEndUtc", "DayEndUtc", now + TimeUnit.DAYS.toMillis(1));
                        if (now < dayStart || now > dayEnd) continue;
                        addFence(fences, id, lat, lng, 2000f);
                        addFence(fences, id, lat, lng, 200f);
                        if (fences.size() >= 10) break; // Five orders, two rings each.
                    }
                    register(context, fences);
                } catch (Exception e) {
                    android.util.Log.e(TAG, "Invalid arrival orders response", e);
                } finally {
                    response.close();
                    SYNC_IN_FLIGHT.set(false);
                }
            }
        });
    }

    private static void startPeriodicReconciliation(Context context) {
        synchronized (ArrivalGeofenceManager.class) {
            if (reconcileTask != null && !reconcileTask.isCancelled()) return;
            reconcileTask = RECONCILER.scheduleWithFixedDelay(() -> {
                if (hasCurrentConsent(context) && hasLocationPermissions(context)) start(context);
                else stopPeriodicReconciliation();
            }, 60, 60, TimeUnit.SECONDS);
        }
    }

    private static void stopPeriodicReconciliation() {
        synchronized (ArrivalGeofenceManager.class) {
            if (reconcileTask != null) reconcileTask.cancel(false);
            reconcileTask = null;
        }
    }

    private static long timestamp(JSONObject order, String key1, String key2, long fallback) {
        String raw = first(order, key1, key2);
        if (raw.isEmpty()) return fallback;
        try { return OffsetDateTime.parse(raw).toInstant().toEpochMilli(); }
        catch (DateTimeParseException ignored) {
            try { return Instant.parse(raw).toEpochMilli(); }
            catch (DateTimeParseException ignoredAgain) { return fallback; }
        }
    }

    private static void addFence(List<Geofence> list, String id, double lat, double lng, float radius) {
        String ring = radius >= 1000 ? "2000" : "200";
        list.add(new Geofence.Builder().setRequestId("arrival:" + ring + ":" + id)
                .setCircularRegion(lat, lng, radius)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setLoiteringDelay(0).build());
    }

    private static void register(Context context, List<Geofence> fences) {
        GeofencingClient client = LocationServices.getGeofencingClient(context);
        PendingIntent operation = pendingIntent(context);

        // Replace, rather than append, the previous set. This removes stale
        // locations when orders are completed, cancelled or no longer active.
        client.removeGeofences(operation).addOnSuccessListener(ignored -> {
            if (!hasCurrentConsent(context) || !hasLocationPermissions(context) || fences.isEmpty()) return;
            GeofencingRequest request = new GeofencingRequest.Builder()
                    .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                    .addGeofences(fences).build();
            client.addGeofences(request, operation)
                    .addOnFailureListener(e -> android.util.Log.w(TAG, "Could not register arrival geofences", e));
        }).addOnFailureListener(e -> {
            android.util.Log.w(TAG, "Could not clear previous arrival geofences", e);
            // Do not append a possibly stale set when replacement could not be guaranteed.
        });
    }

    public static void stop(Context context) {
        stopPeriodicReconciliation();
        SYNC_IN_FLIGHT.set(false);
        LocationServices.getGeofencingClient(context).removeGeofences(pendingIntent(context));
    }

    static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, ArrivalGeofenceReceiver.class).setAction(GEOFENCE_ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_MUTABLE;
        return PendingIntent.getBroadcast(context, 7402, intent, flags);
    }

    static boolean hasLocationPermissions(Context context) {
        boolean foreground = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean background = Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return foreground && background;
    }

    private static String first(JSONObject o, String... keys) {
        for (String key : keys) { String v = o.optString(key, ""); if (!v.isEmpty() && !"null".equals(v)) return v; }
        return "";
    }
    private static double number(JSONObject o, String... keys) {
        for (String key : keys) if (o.has(key)) {
            Object value = o.opt(key);
            try { return value instanceof Number ? ((Number)value).doubleValue() : Double.parseDouble(String.valueOf(value)); }
            catch (Exception ignored) {}
        }
        return 0;
    }
    private static String tokenHash(String token) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte b : digest) out.append(String.format(java.util.Locale.US, "%02x", b));
            return out.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}

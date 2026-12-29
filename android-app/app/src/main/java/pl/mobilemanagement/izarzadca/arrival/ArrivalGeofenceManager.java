package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.app.PendingIntent;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.location.Location;
import android.os.Looper;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.FusedLocationProviderClient;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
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
 * Opt-in arrival geofences using the canonical .NET 10 mobile API.
 * Tracking remains disabled until the API contract is merged, deployed and smoke-tested.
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
    private static final long LOCATION_UPLOAD_MIN_INTERVAL_MS = 15_000L;
    private static final long MAX_LOCATION_AGE_MS = 45_000L;
    private static final float MAX_LOCATION_ACCURACY_METERS = 100f;
    private static final Set<String> ACTIVE_ORDER_IDS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> LAST_UPLOAD_MS = new ConcurrentHashMap<>();
    private static FusedLocationProviderClient fusedLocationClient;
    private static LocationCallback locationCallback;
    private static final okhttp3.MediaType JSON = okhttp3.MediaType.parse("application/json; charset=utf-8");

    // The exact routes are implemented in backend PR #40, but that PR is not
    // merged/deployed yet. Do not activate background location uploads until
    // api.serviceapp.mobi has the routes and authenticated smoke tests pass.
    private static final boolean ARRIVAL_API_CONTRACT_AVAILABLE = false;

    public static boolean isArrivalApiAvailable() { return ARRIVAL_API_CONTRACT_AVAILABLE; }

    private ArrivalGeofenceManager() {}

    public static String token(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("token", null);
    }

    public static String authorizationHeader(String rawToken) {
        if (rawToken == null) return null;
        String normalized = rawToken.trim();
        while (normalized.regionMatches(true, 0, "Bearer ", 0, 7)) {
            normalized = normalized.substring(7).trim();
        }
        return normalized.isEmpty() ? null : "Bearer " + normalized;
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
        if (!isArrivalApiAvailable()) {
            stop(context);
            android.util.Log.i(TAG, "Arrival tracking disabled: server API contract is not available");
            return;
        }
        // A revoked consent or a permission removed in Android Settings must also
        // remove any registrations left by an earlier app session.
        if (!hasCurrentConsent(context) || !hasLocationPermissions(context)) {
            stop(context);
            return;
        }
        startPeriodicReconciliation(context.getApplicationContext());
        if (!SYNC_IN_FLIGHT.compareAndSet(false, true)) return;
        String authorization = authorizationHeader(token(context));
        if (authorization == null) {
            SYNC_IN_FLIGHT.set(false);
            stop(context);
            return;
        }
        Request request = new Request.Builder().url(BuildConfig.CORE_API_BASE_URL + "Provider/Arrival/Orders")
                .header("Authorization", authorization).get().build();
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
                    ACTIVE_ORDER_IDS.clear();
                    long nextFutureStart = Long.MAX_VALUE;
                    String nextFutureOrderId = "";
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
                        if (now < dayStart) {
                            if (dayStart < nextFutureStart) { nextFutureStart = dayStart; nextFutureOrderId = id; }
                            continue;
                        }
                        if (now > dayEnd) continue;
                        ACTIVE_ORDER_IDS.add(id);
                        addFence(fences, id, lat, lng, 2000f);
                        addFence(fences, id, lat, lng, 200f);
                        if (fences.size() >= 10) break; // Five orders, two rings each.
                    }
                    scheduleFutureWakeup(context.getApplicationContext(), nextFutureStart, nextFutureOrderId);
                    register(context, fences);
                    if (!ACTIVE_ORDER_IDS.isEmpty()) startLocationUpdates(context.getApplicationContext());
                    else stopLocationUpdates(context.getApplicationContext());
                } catch (Exception e) {
                    android.util.Log.e(TAG, "Invalid arrival orders response", e);
                } finally {
                    response.close();
                    SYNC_IN_FLIGHT.set(false);
                }
            }
        });
    }

    private static void scheduleFutureWakeup(Context context, long triggerAtMillis, String orderId) {
        Intent intent = new Intent(context, ArrivalWakeupReceiver.class).setAction("pl.serviceapp.ARRIVAL_WAKEUP");
        PendingIntent alarmIntent = PendingIntent.getBroadcast(context, 7403, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        if (triggerAtMillis == Long.MAX_VALUE || orderId == null || orderId.isEmpty()) {
            alarms.cancel(alarmIntent);
            return;
        }
        intent.putExtra("orderId", orderId);
        // Recreate PendingIntent after adding extras so the alarm carries the next visit id.
        alarmIntent = PendingIntent.getBroadcast(context, 7403, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        long trigger = Math.max(System.currentTimeMillis() + 60_000L, triggerAtMillis);
        if (Build.VERSION.SDK_INT >= 23) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, alarmIntent);
        else alarms.set(AlarmManager.RTC_WAKEUP, trigger, alarmIntent);
    }

    private static void startLocationUpdates(Context context) {
        if (!hasCurrentConsent(context) || !hasLocationPermissions(context) || ACTIVE_ORDER_IDS.isEmpty()) return;
        if (locationCallback != null) return;
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(context);
        LocationRequest request = LocationRequest.create()
                .setPriority(LocationRequest.PRIORITY_HIGH_ACCURACY)
                .setInterval(LOCATION_UPLOAD_MIN_INTERVAL_MS)
                .setFastestInterval(10_000L)
                .setSmallestDisplacement(25f);
        locationCallback = new LocationCallback() {
            @Override public void onLocationResult(LocationResult result) {
                if (result == null || result.getLastLocation() == null) return;
                Location location = result.getLastLocation();
                long age = Math.abs(System.currentTimeMillis() - location.getTime());
                if (age > MAX_LOCATION_AGE_MS || !location.hasAccuracy()
                        || location.getAccuracy() < 0 || location.getAccuracy() > MAX_LOCATION_ACCURACY_METERS
                        || Math.abs(location.getLatitude()) > 90 || Math.abs(location.getLongitude()) > 180) return;
                long now = System.currentTimeMillis();
                for (String orderId : new ArrayList<>(ACTIVE_ORDER_IDS)) {
                    Long last = LAST_UPLOAD_MS.get(orderId);
                    if (last != null && now - last < LOCATION_UPLOAD_MIN_INTERVAL_MS) continue;
                    LAST_UPLOAD_MS.put(orderId, now);
                    uploadLocation(context, orderId, location);
                }
            }
        };
        try {
            fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
                    .addOnFailureListener(e -> {
                        android.util.Log.w(TAG, "Could not start arrival location updates", e);
                        locationCallback = null;
                    });
        } catch (SecurityException e) {
            android.util.Log.w(TAG, "Location permission was revoked", e);
        }
    }

    private static void stopLocationUpdates(Context context) {
        if (fusedLocationClient != null && locationCallback != null) fusedLocationClient.removeLocationUpdates(locationCallback);
        locationCallback = null;
        ACTIVE_ORDER_IDS.clear();
        LAST_UPLOAD_MS.clear();
    }

    private static void uploadLocation(Context context, String orderId, Location location) {
        if (!hasCurrentConsent(context)) return;
        String auth = authorizationHeader(token(context));
        if (auth == null) return;
        try {
            JSONObject body = new JSONObject();
            body.put("latitude", location.getLatitude());
            body.put("longitude", location.getLongitude());
            body.put("accuracy", location.getAccuracy());
            SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            utc.setTimeZone(TimeZone.getTimeZone("UTC"));
            body.put("capturedUtc", utc.format(new Date(location.getTime())));
            body.put("mock", Build.VERSION.SDK_INT >= 18 && location.isFromMockProvider());
            Request request = new Request.Builder()
                    .url(BuildConfig.CORE_API_BASE_URL + "Provider/Arrival/" + java.net.URLEncoder.encode(orderId, "UTF-8") + "/Location")
                    .header("Authorization", auth)
                    .post(okhttp3.RequestBody.create(JSON, body.toString())).build();
            HTTP.newCall(request).enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException e) {
                    android.util.Log.w(TAG, "Arrival location upload failed", e);
                }
                @Override public void onResponse(Call call, Response response) throws IOException {
                    try {
                        if (!response.isSuccessful() || response.body() == null) return;
                        JSONObject result = new JSONObject(response.body().string());
                        boolean shouldStop = result.optBoolean("stop", result.optBoolean("Stop", false));
                        String status = result.optString("status", result.optString("Status", "")).toLowerCase(Locale.ROOT);
                        if (shouldStop || "arrived".equals(status) || "completed".equals(status)
                                || "canceled".equals(status) || "cancelled".equals(status)) {
                            ACTIVE_ORDER_IDS.remove(orderId);
                            LAST_UPLOAD_MS.remove(orderId);
                            LocationServices.getGeofencingClient(context).removeGeofences(
                                    java.util.Arrays.asList("arrival:2000:" + orderId, "arrival:200:" + orderId));
                            if (ACTIVE_ORDER_IDS.isEmpty()) stopLocationUpdates(context);
                        }
                    } catch (Exception e) {
                        android.util.Log.w(TAG, "Could not process arrival location response", e);
                    } finally { response.close(); }
                }
            });
        } catch (Exception e) {
            android.util.Log.w(TAG, "Could not create arrival location payload", e);
        }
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
        stopLocationUpdates(context);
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

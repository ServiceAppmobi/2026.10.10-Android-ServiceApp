package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import pl.mobilemanagement.izarzadca.BuildConfig;

import androidx.core.content.ContextCompat;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;

import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Receives an entry transition and reports a recent, accurate device fix to the existing API. */
public class ArrivalGeofenceReceiver extends BroadcastReceiver {
    private static final String BASE_URL = BuildConfig.CORE_API_BASE_URL;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build();
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final long MAX_LOCATION_AGE_MS = 45_000L;
    private static final float MAX_LOCATION_ACCURACY_METERS = 100f;
    private static final long FRESH_FIX_TIMEOUT_MS = 12_000L;

    private static final class Completion {
        private final PendingResult pending;
        private final AtomicBoolean finished = new AtomicBoolean(false);
        Completion(PendingResult pending) { this.pending = pending; }
        void finish() {
            if (finished.compareAndSet(false, true)) pending.finish();
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!ArrivalGeofenceManager.isArrivalApiAvailable()) return;
        if (!ArrivalGeofenceManager.hasCurrentConsent(context)) return;
        GeofencingEvent event = GeofencingEvent.fromIntent(intent);
        if (event == null || event.hasError() || event.getGeofenceTransition() != Geofence.GEOFENCE_TRANSITION_ENTER) return;
        if (event.getTriggeringGeofences() == null || event.getTriggeringGeofences().isEmpty()) return;

        // A single transition can contain both the 2 km and 200 m rings for one order.
        java.util.LinkedHashSet<String> orderIds = new java.util.LinkedHashSet<>();
        for (Geofence fence : event.getTriggeringGeofences()) {
            String[] parts = fence.getRequestId().split(":", 3);
            if (parts.length == 3 && "arrival".equals(parts[0]) && !parts[2].isEmpty()) orderIds.add(parts[2]);
        }
        if (orderIds.isEmpty()) return;
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;

        Completion completion = new Completion(goAsync());
        com.google.android.gms.location.FusedLocationProviderClient client =
                LocationServices.getFusedLocationProviderClient(context.getApplicationContext());
        Handler handler = new Handler(Looper.getMainLooper());
        AtomicBoolean resolved = new AtomicBoolean(false);
        final LocationCallback[] callbackHolder = new LocationCallback[1];

        Runnable timeout = () -> {
            if (!resolved.compareAndSet(false, true)) return;
            if (callbackHolder[0] != null) client.removeLocationUpdates(callbackHolder[0]);
            android.util.Log.w("ServiceAppArrival", "Timed out waiting for a fresh arrival location");
            completion.finish();
        };
        handler.postDelayed(timeout, FRESH_FIX_TIMEOUT_MS);

        try {
            client.getLastLocation().addOnSuccessListener(last -> {
                if (resolved.get()) return;
                if (isUsable(last)) {
                    if (resolved.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeout);
                        uploadForOrders(context, orderIds, last, completion);
                    }
                    return;
                }

                // Cached location is missing, stale or inaccurate: request one fresh GPS/network fix.
                LocationRequest request = LocationRequest.create()
                        .setPriority(LocationRequest.PRIORITY_HIGH_ACCURACY)
                        .setInterval(1_000L)
                        .setFastestInterval(500L)
                        .setNumUpdates(1);
                callbackHolder[0] = new LocationCallback() {
                    @Override public void onLocationResult(LocationResult result) {
                        Location fresh = result == null ? null : result.getLastLocation();
                        if (!resolved.compareAndSet(false, true)) return;
                        handler.removeCallbacks(timeout);
                        client.removeLocationUpdates(this);
                        if (isUsable(fresh)) uploadForOrders(context, orderIds, fresh, completion);
                        else completion.finish();
                    }
                };
                try {
                    client.requestLocationUpdates(request, callbackHolder[0], Looper.getMainLooper())
                            .addOnFailureListener(error -> {
                                if (resolved.compareAndSet(false, true)) {
                                    handler.removeCallbacks(timeout);
                                    completion.finish();
                                }
                            });
                } catch (SecurityException error) {
                    if (resolved.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeout);
                        completion.finish();
                    }
                }
            }).addOnFailureListener(error -> {
                if (resolved.compareAndSet(false, true)) {
                    handler.removeCallbacks(timeout);
                    completion.finish();
                }
            });
        } catch (SecurityException error) {
            handler.removeCallbacks(timeout);
            completion.finish();
        }
    }

    private static boolean isUsable(Location location) {
        return location != null
                && Math.abs(System.currentTimeMillis() - location.getTime()) <= MAX_LOCATION_AGE_MS
                && location.hasAccuracy()
                && location.getAccuracy() >= 0
                && location.getAccuracy() <= MAX_LOCATION_ACCURACY_METERS
                && Math.abs(location.getLatitude()) <= 90
                && Math.abs(location.getLongitude()) <= 180;
    }

    private void uploadForOrders(Context context, java.util.Set<String> orderIds, Location location, Completion completion) {
        if (orderIds.isEmpty()) {
            completion.finish();
            return;
        }
        java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(orderIds.size());
        for (String orderId : orderIds) {
            upload(context, orderId, location, () -> {
                if (remaining.decrementAndGet() == 0) completion.finish();
            });
        }
    }

    private void upload(Context context, String orderId, Location location, Runnable onComplete) {
        String token = ArrivalGeofenceManager.token(context);
        if (token == null || token.isEmpty() || !ArrivalGeofenceManager.hasCurrentConsent(context)) {
            onComplete.run();
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("latitude", location.getLatitude());
            body.put("longitude", location.getLongitude());
            body.put("accuracy", location.getAccuracy());
            SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            utc.setTimeZone(TimeZone.getTimeZone("UTC"));
            body.put("capturedUtc", utc.format(new Date(location.getTime())));
            body.put("mock", android.os.Build.VERSION.SDK_INT >= 18 && location.isFromMockProvider());
            Request request = new Request.Builder()
                    .url(BASE_URL + "Provider/Arrival/" + java.net.URLEncoder.encode(orderId, "UTF-8") + "/Location")
                    .header("Authorization", token)
                    .post(RequestBody.create(JSON, body.toString()))
                    .build();
            HTTP.newCall(request).enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException error) {
                    android.util.Log.w("ServiceAppArrival", "Arrival location upload failed", error);
                    onComplete.run();
                }
                @Override public void onResponse(Call call, Response response) {
                    try {
                        if (!response.isSuccessful() || response.body() == null) {
                            android.util.Log.w("ServiceAppArrival", "Arrival upload HTTP " + response.code());
                            return;
                        }
                        JSONObject result = new JSONObject(response.body().string());
                        boolean shouldStop = result.optBoolean("stop", result.optBoolean("Stop", false));
                        String status = result.optString("status", result.optString("Status", "")).toLowerCase(Locale.ROOT);
                        if (shouldStop || "arrived".equals(status) || "completed".equals(status)
                                || "canceled".equals(status) || "cancelled".equals(status)) {
                            LocationServices.getGeofencingClient(context)
                                    .removeGeofences(java.util.Arrays.asList(
                                            "arrival:2000:" + orderId, "arrival:200:" + orderId));
                        }
                    } catch (Exception error) {
                        android.util.Log.w("ServiceAppArrival", "Could not process arrival response", error);
                    } finally {
                        response.close();
                        onComplete.run();
                    }
                }
            });
        } catch (Exception error) {
            android.util.Log.e("ServiceAppArrival", "Could not create arrival payload", error);
            onComplete.run();
        }
    }
}

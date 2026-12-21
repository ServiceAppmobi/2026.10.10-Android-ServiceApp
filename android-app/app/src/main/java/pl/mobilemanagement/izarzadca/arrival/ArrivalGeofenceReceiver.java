package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import pl.mobilemanagement.izarzadca.BuildConfig;

import androidx.core.content.ContextCompat;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;
import com.google.android.gms.location.LocationServices;

import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Receives an entry transition and reports a fresh-enough device fix to the existing API. */
public class ArrivalGeofenceReceiver extends BroadcastReceiver {
    private static final String BASE_URL = BuildConfig.BASE_URL;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build();
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    @Override public void onReceive(Context context, Intent intent) {
        if (!ArrivalGeofenceManager.hasCurrentConsent(context)) return;
        GeofencingEvent event = GeofencingEvent.fromIntent(intent);
        if (event == null || event.hasError() || event.getGeofenceTransition() != Geofence.GEOFENCE_TRANSITION_ENTER) return;
        if (event.getTriggeringGeofences() == null || event.getTriggeringGeofences().isEmpty()) return;
        String requestId = event.getTriggeringGeofences().get(0).getRequestId();
        String[] parts = requestId.split(":", 3);
        if (parts.length != 3 || !"arrival".equals(parts[0])) return;
        String orderId = parts[2];
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;

        PendingResult pending = goAsync();
        LocationServices.getFusedLocationProviderClient(context).getLastLocation()
                .addOnSuccessListener(location -> {
                    if (location != null && Math.abs(System.currentTimeMillis() - location.getTime()) <= 45000
                            && location.hasAccuracy() && location.getAccuracy() <= 100f) {
                        upload(context, orderId, requestId, location, pending);
                    } else {
                        pending.finish();
                    }
                })
                .addOnFailureListener(e -> pending.finish());
    }

    private void upload(Context context, String orderId, String requestId, Location location, PendingResult pending) {
        String token = ArrivalGeofenceManager.token(context);
        if (token == null || token.isEmpty() || !ArrivalGeofenceManager.hasCurrentConsent(context)) {
            pending.finish();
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
            Request request = new Request.Builder().url(BASE_URL + "Provider/Arrival/" + java.net.URLEncoder.encode(orderId, "UTF-8") + "/Location")
                    .header("Authorization", token).post(RequestBody.create(JSON, body.toString())).build();
            HTTP.newCall(request).enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException e) {
                    android.util.Log.w("ServiceAppArrival", "Arrival location upload failed", e);
                    pending.finish();
                }
                @Override public void onResponse(Call call, Response response) {
                    try {
                        if (!response.isSuccessful()) {
                            android.util.Log.w("ServiceAppArrival", "Arrival upload HTTP " + response.code());
                            return;
                        }
                        if (response.body() == null) return;
                        String raw = response.body().string();
                        JSONObject result = new JSONObject(raw);
                        boolean shouldStop = result.optBoolean("stop", result.optBoolean("Stop", false));
                        String status = result.optString("status", result.optString("Status", "")).toLowerCase(Locale.ROOT);
                        if (shouldStop || "arrived".equals(status) || "completed".equals(status)
                                || "canceled".equals(status) || "cancelled".equals(status)) {
                            com.google.android.gms.location.LocationServices.getGeofencingClient(context)
                                    .removeGeofences(java.util.Collections.singletonList(requestId));
                        }
                    } catch (Exception e) {
                        android.util.Log.w("ServiceAppArrival", "Could not process arrival response", e);
                    } finally {
                        response.close();
                        pending.finish();
                    }
                }
            });
        } catch (Exception e) {
            android.util.Log.e("ServiceAppArrival", "Could not create arrival payload", e);
            pending.finish();
        }
    }
}

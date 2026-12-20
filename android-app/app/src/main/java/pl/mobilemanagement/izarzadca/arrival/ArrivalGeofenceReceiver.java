package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;

import androidx.core.content.ContextCompat;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;
import com.google.android.gms.location.LocationServices;

import org.json.JSONObject;

import java.io.IOException;
import java.time.Instant;
import java.util.Locale;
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
    private static final String BASE_URL = "https://api-mobile-eu.propertiesplatform.com/api/";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build();
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    @Override public void onReceive(Context context, Intent intent) {
        if (!ArrivalGeofenceManager.hasCurrentConsent(context)) return;
        GeofencingEvent event = GeofencingEvent.fromIntent(intent);
        if (event == null || event.hasError() || event.getGeofenceTransition() != Geofence.GEOFENCE_TRANSITION_ENTER) return;
        String requestId = event.getTriggeringGeofences().isEmpty() ? "" : event.getTriggeringGeofences().get(0).getRequestId();
        String[] parts = requestId.split(":", 3);
        if (parts.length != 3 || !"arrival".equals(parts[0])) return;
        String orderId = parts[2];
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;

        PendingResult pending = goAsync();
        LocationServices.getFusedLocationProviderClient(context).getLastLocation()
                .addOnSuccessListener(location -> {
                    if (location != null && Math.abs(System.currentTimeMillis() - location.getTime()) <= 45000
                            && location.hasAccuracy() && location.getAccuracy() <= 100f) {
                        upload(context, orderId, location);
                    }
                    pending.finish();
                })
                .addOnFailureListener(e -> pending.finish());
    }

    private void upload(Context context, String orderId, Location location) {
        String token = ArrivalGeofenceManager.token(context);
        if (token == null || token.isEmpty() || !ArrivalGeofenceManager.hasCurrentConsent(context)) return;
        try {
            JSONObject body = new JSONObject();
            body.put("latitude", location.getLatitude());
            body.put("longitude", location.getLongitude());
            body.put("accuracy", location.getAccuracy());
            body.put("capturedUtc", Instant.ofEpochMilli(location.getTime()).toString());
            body.put("mock", false);
            Request request = new Request.Builder().url(BASE_URL + "Provider/Arrival/" + java.net.URLEncoder.encode(orderId, "UTF-8") + "/Location")
                    .header("Authorization", token).post(RequestBody.create(JSON, body.toString())).build();
            HTTP.newCall(request).enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException e) { android.util.Log.w("ServiceAppArrival", "Arrival location upload failed", e); }
                @Override public void onResponse(Call call, Response response) {
                    if (!response.isSuccessful()) android.util.Log.w("ServiceAppArrival", "Arrival upload HTTP " + response.code());
                    response.close();
                }
            });
        } catch (Exception e) { android.util.Log.e("ServiceAppArrival", "Could not create arrival payload", e); }
    }
}

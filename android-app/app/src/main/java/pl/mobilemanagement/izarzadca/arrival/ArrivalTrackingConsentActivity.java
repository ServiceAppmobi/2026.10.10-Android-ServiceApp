package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Consent and runtime-permission flow. Permission callbacks are delegated by MainActivity. */
public final class ArrivalTrackingConsentActivity {
    public static final int REQUEST_FOREGROUND = 7410;
    public static final int REQUEST_BACKGROUND = 7411;
    private static final String ASKED_HASH = "arrival_consent_asked_token_hash";

    private ArrivalTrackingConsentActivity() {}

    public static void maybePrompt(Activity activity, boolean providerAccount) {
        if (!ArrivalGeofenceManager.isArrivalApiAvailable()) return;
        if (!providerAccount) return;
        if (ArrivalGeofenceManager.hasCurrentConsent(activity)) {
            ArrivalGeofenceManager.start(activity);
            return;
        }
        String token = ArrivalGeofenceManager.token(activity);
        if (token == null || token.isEmpty()) return;
        String tokenHash = ArrivalGeofenceManager.fingerprint(token);
        String asked = activity.getSharedPreferences(ArrivalGeofenceManager.PREFS, Activity.MODE_PRIVATE)
                .getString(ASKED_HASH, null);
        if (tokenHash.equals(asked) || activity.isFinishing() || activity.isDestroyed()) return;

        new AlertDialog.Builder(activity)
                .setTitle("Śledzenie przyjazdu")
                .setMessage("Możesz dobrowolnie włączyć lokalizację, aby ServiceApp wykrywał zbliżanie się do klienta. Lokalizacja będzie wysyłana wyłącznie dla aktywnych zleceń i tylko po udzieleniu zgody. Zgodę możesz wycofać w ustawieniach aplikacji.")
                .setNegativeButton("Nie teraz", (d, w) -> activity.getSharedPreferences(ArrivalGeofenceManager.PREFS, Activity.MODE_PRIVATE)
                        .edit().putString(ASKED_HASH, tokenHash).apply())
                .setPositiveButton("Zgadzam się", (d, w) -> {
                    activity.getSharedPreferences(ArrivalGeofenceManager.PREFS, Activity.MODE_PRIVATE)
                            .edit().putString(ASKED_HASH, tokenHash).apply();
                    ArrivalGeofenceManager.grantConsent(activity);
                    requestPermissions(activity);
                }).show();
    }

    private static void requestPermissions(Activity activity) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_FOREGROUND);
        } else requestBackground(activity);
    }

    private static void requestBackground(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29 &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQUEST_BACKGROUND);
        } else ArrivalGeofenceManager.start(activity);
    }

    public static void openSettings(Activity activity) {
        if (!ArrivalGeofenceManager.isArrivalApiAvailable()) {
            new AlertDialog.Builder(activity).setTitle("Śledzenie przyjazdu")
                    .setMessage("Śledzenie przyjazdu nie jest obecnie dostępne na serwerze. Lokalizacja nie jest wysyłana."
                            + " / Arrival tracking is not currently available on the server. No location is being sent.")
                    .setPositiveButton("OK", (d, w) -> {})
                    .show();
            return;
        }
        if (ArrivalGeofenceManager.hasCurrentConsent(activity)) {
            new AlertDialog.Builder(activity).setTitle("Śledzenie przyjazdu")
                    .setMessage("Śledzenie lokalizacji jest włączone dla aktywnych zleceń.")
                    .setNegativeButton("Zamknij", (d, w) -> {})
                    .setPositiveButton("Wyłącz zgodę", (d, w) -> ArrivalGeofenceManager.revokeConsent(activity)).show();
        } else {
            activity.getSharedPreferences(ArrivalGeofenceManager.PREFS, Activity.MODE_PRIVATE).edit().remove(ASKED_HASH).apply();
            maybePrompt(activity, true);
        }
    }

    public static void handlePermissionResult(Activity activity, int requestCode, int[] grantResults) {
        boolean granted = grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQUEST_FOREGROUND) {
            if (granted) requestBackground(activity);
            else {
                ArrivalGeofenceManager.revokeConsent(activity);
                Toast.makeText(activity, "Bez uprawnienia lokalizacji śledzenie przyjazdu pozostaje wyłączone.", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQUEST_BACKGROUND) {
            if (granted) ArrivalGeofenceManager.start(activity);
            else Toast.makeText(activity, "Aby wykrywać przyjazd w tle, włącz lokalizację w tle w ustawieniach systemu.", Toast.LENGTH_LONG).show();
        }
    }
}

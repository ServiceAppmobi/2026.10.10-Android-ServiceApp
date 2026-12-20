package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Explicit, revocable opt-in for provider arrival-location geofencing. */
public class ArrivalTrackingConsentActivity extends AppCompatActivity {
    private static final int REQUEST_FOREGROUND = 7410;
    private static final int REQUEST_BACKGROUND = 7411;

    public static void maybePrompt(Activity activity, boolean providerAccount) {
        if (!providerAccount || ArrivalGeofenceManager.hasCurrentConsent(activity)) {
            if (providerAccount) ArrivalGeofenceManager.start(activity);
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new AlertDialog.Builder(activity)
                .setTitle("Śledzenie przyjazdu")
                .setMessage("Możesz dobrowolnie włączyć lokalizację, aby ServiceApp informował o zbliżaniu się do klienta. Lokalizacja będzie wysyłana tylko dla aktywnych zleceń i tylko po udzieleniu zgody. Możesz ją wyłączyć w każdej chwili w ustawieniach aplikacji.")
                .setNegativeButton("Nie teraz", (d, w) -> {})
                .setNeutralButton("Wyłącz", (d, w) -> ArrivalGeofenceManager.revokeConsent(activity))
                .setPositiveButton("Zgadzam się", (d, w) -> {
                    ArrivalGeofenceManager.grantConsent(activity);
                    requestPermissions(activity);
                }).show();
    }

    private static void requestPermissions(Activity activity) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_FOREGROUND);
            return;
        }
        requestBackground(activity);
    }

    private static void requestBackground(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29 &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQUEST_BACKGROUND);
        } else {
            ArrivalGeofenceManager.start(activity);
        }
    }

    @Override protected void onCreate(@Nullable Bundle state) { super.onCreate(state); finish(); }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_FOREGROUND) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) requestBackground(this);
            else { ArrivalGeofenceManager.revokeConsent(this); Toast.makeText(this, "Bez uprawnienia lokalizacji śledzenie przyjazdu pozostaje wyłączone.", Toast.LENGTH_LONG).show(); }
        } else if (requestCode == REQUEST_BACKGROUND) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) ArrivalGeofenceManager.start(this);
            else Toast.makeText(this, "Aby wykrywać przyjazd w tle, włącz lokalizację w tle w ustawieniach systemu.", Toast.LENGTH_LONG).show();
        }
    }
}

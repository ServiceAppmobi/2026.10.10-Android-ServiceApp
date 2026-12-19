package pl.mobilemanagement.izarzadca.arrival;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Explicit disclosure and opt-in for provider arrival-location functionality. */
public class ArrivalConsentActivity extends AppCompatActivity {
    private static final int REQUEST_LOCATION = 7412;
    private static final String ARRIVAL_ORDERS_URL =
            "https://api-mobile-eu.propertiesplatform.com/api/Provider/Arrival/Orders";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final OkHttpClient client = new OkHttpClient();
    private TextView readiness;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ArrivalConsentStore.markAsked(this);
        setTitle("ServiceApp — zgoda na lokalizację");

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        content.setBackgroundColor(0xFFFFFFFF);

        TextView heading = new TextView(this);
        heading.setText("Powiadomienia o przyjeździe");
        heading.setTextColor(0xFF123B70);
        heading.setTextSize(22);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, 0, 0, dp(18));
        content.addView(heading, matchWrap());

        TextView disclosure = new TextView(this);
        disclosure.setText(
                "Jeśli wyrazisz zgodę, ServiceApp będzie używać lokalizacji urządzenia, " +
                "aby pomagać w obsłudze aktywnych zleceń i informować o zbliżaniu się do adresu klienta. " +
                "Lokalizacja jest wysyłana do istniejącego serwera ServiceApp wyłącznie w związku " +
                "z aktywnymi zleceniami. Zgodę możesz wycofać; po wylogowaniu zgoda tej sesji jest kasowana.\n\n" +
                "Aby funkcja działała niezawodnie, Android może wymagać zezwolenia na lokalizację " +
                "podczas korzystania z aplikacji oraz — zależnie od wersji systemu — osobnego " +
                "zezwolenia na lokalizację w tle."
        );
        disclosure.setTextColor(0xFF263238);
        disclosure.setTextSize(16);
        content.addView(disclosure, matchWrap());

        readiness = new TextView(this);
        readiness.setText("Sprawdzam dostępność usługi…");
        readiness.setTextColor(0xFF345A83);
        readiness.setTextSize(14);
        readiness.setPadding(0, dp(18), 0, dp(18));
        content.addView(readiness, matchWrap());

        Button allow = new Button(this);
        allow.setText("Wyrażam zgodę i kontynuuj");
        allow.setOnClickListener(v -> {
            if (!ArrivalConsentStore.grantForCurrentSession(this)) {
                readiness.setText("Sesja wygasła. Zaloguj się ponownie.");
                return;
            }
            requestLocationPermission();
        });
        content.addView(allow, matchWrap());

        Button decline = new Button(this);
        decline.setText("Nie wyrażam zgody");
        decline.setOnClickListener(v -> {
            ArrivalConsentStore.decline(this);
            setResult(RESULT_CANCELED);
            finish();
        });
        content.addView(decline, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
        checkServerReadiness();
    }

    private void checkServerReadiness() {
        String rawToken = getSharedPreferences("izarzadca_preference", MODE_PRIVATE)
                .getString("token", null);
        if (rawToken == null || rawToken.trim().isEmpty()) {
            readiness.setText("Brak aktywnej sesji. Zaloguj się ponownie.");
            return;
        }
        String token = rawToken.trim();
        if (!token.regionMatches(true, 0, "Bearer ", 0, 7)) token = "Bearer " + token;
        final String authorization = token;
        executor.execute(() -> {
            Request request = new Request.Builder().url(ARRIVAL_ORDERS_URL)
                    .header("Authorization", authorization).get().build();
            try (Response response = client.newCall(request).execute()) {
                final String message;
                if (response.code() == 404) {
                    message = "Usługa geofence nie jest jeszcze dostępna na serwerze.";
                } else if (response.code() >= 400) {
                    message = "Serwer odpowiedział HTTP " + response.code() + ".";
                } else {
                    message = "Serwer ServiceApp odpowiada. Po udzieleniu zgody Android poprosi o uprawnienia lokalizacji.";
                }
                runOnUiThread(() -> readiness.setText(message));
            } catch (IOException error) {
                runOnUiThread(() -> readiness.setText(
                        "Nie można sprawdzić serwera. Sprawdź połączenie internetowe i spróbuj ponownie."));
            }
        });
    }

    private void requestLocationPermission() {
        boolean fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (fine || coarse) {
            setResult(RESULT_OK);
            finish();
            return;
        }
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                REQUEST_LOCATION);
    }

    @Override public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                                      @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION) {
            boolean granted = false;
            for (int result : grantResults) granted |= result == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                setResult(RESULT_OK);
                finish();
            } else {
                ArrivalConsentStore.decline(this);
                readiness.setText("Nie przyznano uprawnienia lokalizacji. Śledzenie przyjazdu pozostaje wyłączone.");
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}

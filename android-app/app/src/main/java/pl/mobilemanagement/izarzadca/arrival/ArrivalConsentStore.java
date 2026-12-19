package pl.mobilemanagement.izarzadca.arrival;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Session-bound arrival-location consent. A new login session must consent again. */
public final class ArrivalConsentStore {
    private static final String PREFS = "serviceapp_arrival_consent";
    private static final String KEY_SESSION = "consented_session";
    private static final String KEY_ASKED = "asked";
    private static final String KEY_DECLINED = "declined";

    private ArrivalConsentStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String fingerprint(Context context) {
        String token = context.getApplicationContext()
                .getSharedPreferences("izarzadca_preference", Context.MODE_PRIVATE)
                .getString("token", null);
        if (token == null || token.trim().isEmpty()) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.trim().getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(digest, Base64.NO_WRAP | Base64.URL_SAFE);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean isGranted(Context context) {
        String current = fingerprint(context);
        return current != null && current.equals(prefs(context).getString(KEY_SESSION, null))
                && !prefs(context).getBoolean(KEY_DECLINED, false);
    }

    public static boolean wasAsked(Context context) {
        return prefs(context).getBoolean(KEY_ASKED, false);
    }

    public static void markAsked(Context context) {
        prefs(context).edit().putBoolean(KEY_ASKED, true).apply();
    }

    public static boolean grantForCurrentSession(Context context) {
        String current = fingerprint(context);
        if (current == null) return false;
        prefs(context).edit().putString(KEY_SESSION, current)
                .putBoolean(KEY_ASKED, true).putBoolean(KEY_DECLINED, false).apply();
        return true;
    }

    public static void decline(Context context) {
        prefs(context).edit().remove(KEY_SESSION).putBoolean(KEY_ASKED, true)
                .putBoolean(KEY_DECLINED, true).apply();
    }

    public static void clearOnLogout(Context context) {
        prefs(context).edit().clear().apply();
    }
}

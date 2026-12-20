package pl.mobilemanagement.izarzadca.common.notification.api;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.google.firebase.messaging.FirebaseMessaging;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

import pl.mobilemanagement.izarzadca.tabs.MainActivity;
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi;
import rx.Observable;
import rx.android.schedulers.AndroidSchedulers;
import rx.functions.Action0;
import rx.Scheduler;
import rx.schedulers.Schedulers;
import timber.log.Timber;

public class NotificationRegisterService {
    private static final ExecutorService DEVICE_REGISTRATION_EXECUTOR =
            Executors.newSingleThreadExecutor();
    private static final Scheduler DEVICE_REGISTRATION_SCHEDULER =
            Schedulers.from(DEVICE_REGISTRATION_EXECUTOR);
    private static final AtomicLong DEVICE_REGISTRATION_GENERATION = new AtomicLong();
    private static final Object DEVICE_REGISTRATION_LOCK = new Object();
    private static final String REGISTRATION_PREFS = "serviceapp_notification_registration";
    private static final String KEY_LOGOUT_PENDING = "logout_pending";
    private static final String KEY_ACTIVE_SESSION_FINGERPRINT = "active_session_fingerprint";

    private final NotificationApi notificationApi;
    private final Context context;

    public NotificationRegisterService(NotificationApi notificationApi, Context context) {
        this.notificationApi = notificationApi;
        this.context = context;
    }

    /**
     * Activity startup is tied to the authenticated account session. A recreated
     * Activity with the same token must not cancel an in-progress logout, while a
     * genuinely new login (different token) may start a fresh registration.
     */
    /** Mark logout synchronously so a process death cannot allow token refresh to re-register. */
    public static void markLogoutPending(Context context, String accessToken) {
        synchronized (DEVICE_REGISTRATION_LOCK) {
            android.content.SharedPreferences preferences = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor editor = preferences.edit()
                    .putBoolean(KEY_LOGOUT_PENDING, true);
            // Capture the current session even on older installs that never stored
            // a fingerprint. A process death before TokenDataSource.clear() must
            // not make the still-cached old token look like a fresh login.
            if (accessToken != null && !accessToken.trim().isEmpty()) {
                editor.putString(KEY_ACTIVE_SESSION_FINGERPRINT, fingerprint(accessToken));
            }
            // Invalidate queued/in-flight callbacks in this process even if disk
            // persistence fails. The caller still completes local logout in a finally path.
            DEVICE_REGISTRATION_GENERATION.incrementAndGet();
            if (!editor.commit()) {
                throw new IllegalStateException("Unable to persist notification logout state");
            }
        }
    }

    /** Activity recreation must never clear a pending logout marker. */
    public void registerAuthenticatedSession(String accessToken, Action0 action) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            Timber.w("Skipping FCM registration without an authenticated access token");
            return;
        }

        final String sessionFingerprint = fingerprint(accessToken);
        final long requestGeneration;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            android.content.SharedPreferences preferences = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE);
            if (preferences.getBoolean(KEY_LOGOUT_PENDING, false)) {
                Timber.d("Skipping FCM registration while a durable logout marker is pending");
                return;
            }
            if (!preferences.edit()
                    .putBoolean(KEY_LOGOUT_PENDING, false)
                    .putString(KEY_ACTIVE_SESSION_FINGERPRINT, sessionFingerprint)
                    .commit()) {
                Timber.e("Unable to persist authenticated notification session; skipping FCM registration");
                return;
            }
            requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        }
        enqueueRegistration(true, action, requestGeneration);
    }

    /** Called only after an explicit password/social login or account registration succeeds. */
    public void registerAfterExplicitLogin(String accessToken, Action0 action) {
        long requestGeneration = markExplicitLoginAndGetGeneration(context, accessToken);
        if (requestGeneration < 0L) return;
        enqueueRegistration(true, action, requestGeneration);
    }

    /**
     * Clear a legacy/current logout marker only after an explicit successful
     * login or registration. Registration screens use this before opening MainActivity.
     */
    public static boolean markExplicitLogin(Context context, String accessToken) {
        return markExplicitLoginAndGetGeneration(context, accessToken) >= 0L;
    }

    private static long markExplicitLoginAndGetGeneration(Context context, String accessToken) {
        if (accessToken == null || accessToken.trim().isEmpty()) return -1L;
        final long requestGeneration;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            android.content.SharedPreferences preferences = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE);
            boolean persisted = preferences.edit()
                    .putBoolean(KEY_LOGOUT_PENDING, false)
                    .putString(KEY_ACTIVE_SESSION_FINGERPRINT, fingerprint(accessToken))
                    .commit();
            if (!persisted) {
                Timber.e("Unable to persist explicit login notification session");
                return -1L;
            }
            requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        }
        try {
            ReceptionistApi.INSTANCE.clearLogoutBearerForExplicitLogin(context);
        } catch (Exception error) {
            Timber.e(error, "Unable to clear prior Receptionist logout identity after explicit login");
            return -1L;
        }
        return requestGeneration;
    }

    static boolean shouldBlockAuthenticatedSession(boolean logoutPending, String previousFingerprint, String currentFingerprint) {
        // The presence of a durable marker is sufficient to block Activity startup.
        // Explicit successful login clears it through markExplicitLogin().
        return logoutPending;
    }

    /** Detect an interrupted logout before MainActivity exposes the signed-in UI. */
    public static boolean hasPendingLogoutForSession(Context context, String accessToken) {
        if (accessToken == null || accessToken.trim().isEmpty()) return false;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            android.content.SharedPreferences preferences = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE);
            return preferences.getBoolean(KEY_LOGOUT_PENDING, false);
        }
    }

    private static String fingerprint(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                result.append(String.format(java.util.Locale.US, "%02x", value));
            }
            return result.toString();
        } catch (Exception error) {
            throw new IllegalStateException("Unable to fingerprint authenticated session", error);
        }
    }

    public void registerUserDeviceToPushNotification(boolean isActive, Action0 func) {
        final long requestGeneration;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            // An explicit authenticated app registration starts/continues a session.
            // Logout blocks background token-refresh registrations until the next
            // explicit app registration, so a late FCM callback cannot undo logout.
            context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_LOGOUT_PENDING, !isActive).apply();
            requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        }
        enqueueRegistration(isActive, func, requestGeneration);
    }

    /** Called only by Firebase token refresh while the app may be backgrounded. */
    public void registerFromTokenRefresh() {
        final long requestGeneration;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            boolean logoutPending = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY_LOGOUT_PENDING, false);
            if (logoutPending) {
                Timber.d("Skipping FCM token refresh registration while logout is pending");
                return;
            }
            requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        }
        enqueueRegistration(true, null, requestGeneration);
    }

    private void enqueueRegistration(boolean isActive, Action0 func, long requestGeneration) {
        final AtomicBoolean actionInvoked = new AtomicBoolean(false);
        Action0 completeAction = () -> {
            if (func != null && actionInvoked.compareAndSet(false, true)
                    && DEVICE_REGISTRATION_GENERATION.get() == requestGeneration) {
                func.call();
            }
        };

        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                if (task.getException() != null) {
                    Timber.e(task.getException(), "FCM token retrieval failed");
                }
                // Do not trap the user on the logout screen if Firebase cannot
                // provide a token. The tenant cleanup still runs from LogoutService.
                if (!isActive) completeAction.call();
                return;
            }
            if (DEVICE_REGISTRATION_GENERATION.get() != requestGeneration) {
                return;
            }

            String uuid = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ANDROID_ID);
            Device device = new Device(task.getResult(), uuid, isActive);

            // defer() checks the generation again when this item reaches the
            // single-thread queue. A delayed isActive=true callback therefore
            // cannot run after a newer logout request.
            Observable.defer(() ->
                    DEVICE_REGISTRATION_GENERATION.get() == requestGeneration
                            ? notificationApi.registerOrUpdateDevice(device)
                            : Observable.<Void>empty())
                    .subscribeOn(DEVICE_REGISTRATION_SCHEDULER)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(aVoid -> {
                        // Retrofit Observable<Void> normally completes without
                        // an onNext value; completion below is the reliable signal.
                    }, throwable -> {
                        Timber.e(throwable, "Device registration failed");
                        if (!isActive) completeAction.call();
                    }, completeAction::call);
        });
    }

    public void register(boolean isActive, Action0 action) {
        registerUserDeviceToPushNotification(isActive, action);
    }

    public void communityMemberCheck() {
        notificationApi.checkIfCommunityMember().subscribeOn(Schedulers.io())
                .subscribe(res -> {
                    if (res) {
                        Handler txtsettext = new Handler(Looper.getMainLooper());
                        txtsettext.post(() -> MainActivity.instance.showCommunity());
                    }
                }, throwable -> {
                });
    }
}

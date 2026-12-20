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

import pl.mobilemanagement.izarzadca.tabs.MainActivity;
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

    private final NotificationApi notificationApi;
    private final Context context;

    public NotificationRegisterService(NotificationApi notificationApi, Context context) {
        this.notificationApi = notificationApi;
        this.context = context;
    }

    /**
     * Register only for a genuinely authenticated session. Recreated activities
     * carry the same access-token fingerprint and must not clear a pending logout.
     * A new login with a different token is allowed to start a new registration epoch.
     */
    public void registerAuthenticatedSession(String accessToken, Action0 action) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            Timber.w("Skipping FCM registration without an authenticated access token");
            return;
        }

        final String fingerprint = fingerprint(accessToken);
        final long requestGeneration;
        synchronized (DEVICE_REGISTRATION_LOCK) {
            android.content.SharedPreferences preferences = context.getApplicationContext()
                    .getSharedPreferences(REGISTRATION_PREFS, Context.MODE_PRIVATE);
            boolean logoutPending = preferences.getBoolean(KEY_LOGOUT_PENDING, false);
            String previousFingerprint = preferences.getString(KEY_ACTIVE_SESSION_FINGERPRINT, null);

            // A missing fingerprint is treated conservatively: never let an
            // activity recreation reactivate a device while logout is pending.
            if (logoutPending && (previousFingerprint == null || previousFingerprint.equals(fingerprint))) {
                Timber.d("Skipping FCM registration while the same session is logging out");
                return;
            }

            preferences.edit()
                    .putBoolean(KEY_LOGOUT_PENDING, false)
                    .putString(KEY_ACTIVE_SESSION_FINGERPRINT, fingerprint)
                    .apply();
            requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        }
        enqueueRegistration(true, action, requestGeneration);
    }

    private String fingerprint(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format(java.util.Locale.US, "%02x", value));
            return result.toString();
        } catch (Exception error) {
            // SHA-256 is required by Android; fail closed if the provider is unavailable.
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

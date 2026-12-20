package pl.mobilemanagement.izarzadca.common.notification.api;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.google.firebase.messaging.FirebaseMessaging;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import pl.mobilemanagement.izarzadca.tabs.MainActivity;
import rx.Observable;
import rx.android.schedulers.AndroidSchedulers;
import rx.functions.Action0;
import rx.schedulers.Scheduler;
import rx.schedulers.Schedulers;
import timber.log.Timber;

public class NotificationRegisterService {
    private static final ExecutorService DEVICE_REGISTRATION_EXECUTOR =
            Executors.newSingleThreadExecutor();
    private static final Scheduler DEVICE_REGISTRATION_SCHEDULER =
            Schedulers.from(DEVICE_REGISTRATION_EXECUTOR);
    private static final AtomicLong DEVICE_REGISTRATION_GENERATION = new AtomicLong();

    private final NotificationApi notificationApi;
    private final Context context;

    public NotificationRegisterService(NotificationApi notificationApi, Context context) {
        this.notificationApi = notificationApi;
        this.context = context;
    }

    public void registerUserDeviceToPushNotification(boolean isActive, Action0 func) {
        // A newer login/logout request supersedes callbacks that have not yet
        // reached the API. Requests already in flight are serialized so the
        // final server state follows the order of the latest user action.
        final long requestGeneration = DEVICE_REGISTRATION_GENERATION.incrementAndGet();
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                if (task.getException() != null) {
                    Timber.e(task.getException(), "FCM token retrieval failed");
                }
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
                        if (func != null &&
                                DEVICE_REGISTRATION_GENERATION.get() == requestGeneration) {
                            func.call();
                        }
                    }, throwable -> Timber.e(throwable, "Device registration failed"));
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

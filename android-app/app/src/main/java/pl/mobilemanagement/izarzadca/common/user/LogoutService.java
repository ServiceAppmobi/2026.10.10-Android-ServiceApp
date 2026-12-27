package pl.mobilemanagement.izarzadca.common.user;

import android.content.Context;

import pl.mobilemanagement.izarzadca.common.user.profile.UserProfileDataSource;
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationRegisterService;
import pl.mobilemanagement.izarzadca.arrival.ArrivalGeofenceManager;
import pl.mobilemanagement.izarzadca.common.user.token.TokenDataSource;
import rx.Completable;

public class LogoutService {
    final private TokenDataSource tokenDataSource;
    final private UserProfileDataSource userDataSource;
    final private Context context;

    public LogoutService(TokenDataSource tokenDataSource, UserProfileDataSource userDataSource, Context context) {
        this.tokenDataSource = tokenDataSource;
        this.userDataSource = userDataSource;
        this.context = context.getApplicationContext();
    }

    public void clearPersonalData() {
        // Persist an account-session tombstone before asynchronous FCM cleanup.
        // If the process dies here, MainActivity will finish logout instead of
        // re-registering the previous account's token on the next launch.
        try {
            NotificationRegisterService.markLogoutPending(context, tokenDataSource.getTokenInfo());
        } catch (Exception ignored) {
            // Local logout must continue even if SharedPreferences cannot persist.
        }
        // Stop consent-bound arrival geofences before the authenticated session is cleared.
        try {
            ArrivalGeofenceManager.revokeConsent(context);
        } catch (Exception ignored) {
            // Local logout must continue even if a platform geofence cleanup fails.
        }
        // Capture tenant credentials and start best-effort token removal before
        // local credentials are wiped. The request runs independently of logout.
        try {
            ReceptionistApi.INSTANCE.unregisterCurrentFcmToken(context);
        } catch (Exception ignored) {
            // Do not block local logout on a failed remote unregister attempt.
        }
        tokenDataSource.clear();
        userDataSource.clear();
        try {
            ReceptionistApi.INSTANCE.clearOnLogout(context);
        } catch (Exception ignored) {
            // Do not block local logout on a preference cleanup failure.
        }
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

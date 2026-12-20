package pl.mobilemanagement.izarzadca.common.user;

import android.content.Context;
import android.util.Log;

import pl.mobilemanagement.izarzadca.common.user.profile.UserProfileDataSource;
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi;
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationRegisterService;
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
        // Server-side cleanup is best effort and must never prevent local logout.
        // Each durable step is attempted independently; account credentials are
        // always cleared even if WorkManager/SharedPreferences cannot persist cleanup.
        // Persist the account/session-bound notification tombstone first. If the
        // process is killed during Receptionist cleanup, startup can still finish
        // logout even when tenant credentials have already been invalidated.
        try {
            NotificationRegisterService.markLogoutPending(context, tokenDataSource.getTokenInfo());
        } catch (Exception error) {
            Log.e("LogoutService", "Could not persist notification logout marker; continuing local logout", error);
        }
        try {
            ReceptionistApi.INSTANCE.unregisterCurrentFcmToken(context);
        } catch (Exception error) {
            Log.e("LogoutService", "Could not persist Receptionist FCM cleanup; continuing local logout", error);
        }
        try {
            // Invalidates the Receptionist session before clearing the account token.
            ReceptionistApi.INSTANCE.clearOnLogout(context);
        } catch (Exception error) {
            Log.e("LogoutService", "Could not fully clear Receptionist preferences; continuing local logout", error);
        }
        try {
            tokenDataSource.clear();
            try {
                ReceptionistApi.INSTANCE.clearLogoutBearerAfterLocalTokenRemoval(context);
            } catch (Exception error) {
                Log.e("LogoutService", "Could not retire local Receptionist logout identity", error);
            }
        } catch (Exception error) {
            Log.e("LogoutService", "Could not clear local login token", error);
        }
        try {
            userDataSource.clear();
        } catch (Exception error) {
            Log.e("LogoutService", "Could not clear local user profile", error);
        }
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

package pl.mobilemanagement.izarzadca.common.user;

import android.content.Context;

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
        // Capture tenant credentials and start best-effort token removal before
        // local credentials are wiped. The request runs independently of logout.
        // First commit the durable server-cleanup record. If the process dies before
        // the next step, the account credentials are still intact and startup can
        // safely resume the authenticated session while WorkManager retries cleanup.
        ReceptionistApi.INSTANCE.unregisterCurrentFcmToken(context);
        // Then block delayed Firebase refresh callbacks.
        NotificationRegisterService.markLogoutPending(context, tokenDataSource.getTokenInfo());
        // Remove the previous account's active Receptionist link durably before
        // clearing its login token. If the process dies between these operations,
        // the next account cannot inherit the old tenant credentials.
        ReceptionistApi.INSTANCE.clearOnLogout(context);
        tokenDataSource.clear();
        userDataSource.clear();
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

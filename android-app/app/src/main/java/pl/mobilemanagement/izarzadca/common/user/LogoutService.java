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
        // Stop delayed Firebase refresh callbacks before clearing account credentials.
        NotificationRegisterService.markLogoutPending(context, tokenDataSource.getTokenInfo());
        ReceptionistApi.INSTANCE.unregisterCurrentFcmToken(context);
        tokenDataSource.clear();
        userDataSource.clear();
        ReceptionistApi.INSTANCE.clearOnLogout(context);
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

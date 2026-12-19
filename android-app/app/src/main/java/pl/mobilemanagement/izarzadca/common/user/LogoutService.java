package pl.mobilemanagement.izarzadca.common.user;

import android.content.Context;

import pl.mobilemanagement.izarzadca.common.user.profile.UserProfileDataSource;
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi;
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
        // Deregister the current tenant's device token while the tenant key and
        // login credentials are still available; only then wipe account data.
        ReceptionistApi.INSTANCE.unregisterCurrentFcmToken(context, this::clearLocalPersonalData);
    }

    public void clearLocalPersonalData() {
        tokenDataSource.clear();
        userDataSource.clear();
        ReceptionistApi.INSTANCE.clearOnLogout(context);
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

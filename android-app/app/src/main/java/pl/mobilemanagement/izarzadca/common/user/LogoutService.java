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
        tokenDataSource.clear();
        userDataSource.clear();
        // Receptionist tenant/billing/settings belong to the account, not the
        // device: clear them so the next login never inherits them.
        ReceptionistApi.INSTANCE.clearOnLogout(context);
    }

    public Completable logoutRemovePushKey() {
        return Completable.fromAction(this::clearPersonalData);
    }
}

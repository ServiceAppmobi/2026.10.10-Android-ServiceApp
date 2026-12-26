package pl.mobilemanagement.izarzadca.tabs.profile;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.TextUtils;
import android.widget.Toast;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import pl.mobilemanagement.izarzadca.App;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.model.api.DistanceArea;
import pl.mobilemanagement.izarzadca.common.model.api.SimpleServiceModel;
import pl.mobilemanagement.izarzadca.common.user.profile.UserProfile;
import pl.mobilemanagement.izarzadca.common.user.profile.UserService;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.service.model.ServiceModel;
import pl.mobilemanagement.izarzadca.tabs.profile.api.ProfileApi;
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateProviderApiModel;
import pl.mobilemanagement.izarzadca.tabs.profile.edit.model.UpdateUserApiModel;
import pl.mobilemanagement.izarzadca.tools.api.ApiErrorDialogHelper;
import pl.mobilemanagement.izarzadca.tools.api.progress.ProgressDialog;
import pl.mobilemanagement.izarzadca.tools.rx.Rx;
import retrofit2.HttpException;
import rx.Observable;

/**
 * Shared provider service-area picker used by the Awaiting and Accepted service tabs.
 * It mirrors the iOS service-area flow: fetch the available ranges, update the
 * selected range through Account/service-area, and fall back to UpdateUserData
 * for older WebService deployments that do not expose the dedicated route.
 */
public final class ServiceAreaDialog {

    private ServiceAreaDialog() {
    }

    private static final class PickerData {
        final List<DistanceArea> areas;
        final UserProfile user;

        PickerData(List<DistanceArea> areas, UserProfile user) {
            this.areas = areas;
            this.user = user;
        }
    }

    public static void show(Activity activity, Runnable onUpdated) {
        if (!isUsable(activity)) return;

        ProfileApi profileApi = App.component.provideAuthRetrofit().create(ProfileApi.class);
        UserService userService = App.component.provideUserService();

        Observable.zip(
                profileApi.getDistanceArea(),
                userService.getProfileFromApi(),
                PickerData::new
        )
                .compose(Rx.applySchedulers())
                .compose(ProgressDialog.create(activity))
                .subscribe(
                        data -> showPicker(activity, profileApi, userService, data, onUpdated),
                        error -> {
                            if (isUsable(activity)) ApiErrorDialogHelper.show(activity, error);
                        }
                );
    }

    private static void showPicker(
            Activity activity,
            ProfileApi profileApi,
            UserService userService,
            PickerData data,
            Runnable onUpdated
    ) {
        if (!isUsable(activity)) return;
        if (data.user == null || !data.user.isProvider()
                || data.areas == null || data.areas.isEmpty()) {
            Toast.makeText(activity, R.string.service_area_load_failed, Toast.LENGTH_LONG).show();
            return;
        }

        List<DistanceArea> options = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (DistanceArea area : data.areas) {
            if (area != null && !TextUtils.isEmpty(area.value)) {
                options.add(area);
                labels.add(area.value);
            }
        }
        if (options.isEmpty()) {
            Toast.makeText(activity, R.string.service_area_load_failed, Toast.LENGTH_LONG).show();
            return;
        }

        int selected = 0;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).id == data.user.companyBusinessAreaId) {
                selected = i;
                break;
            }
        }
        final int[] selectedIndex = {selected};

        new AlertDialog.Builder(activity)
                .setTitle(R.string.modify_service_area)
                .setSingleChoiceItems(labels.toArray(new String[0]), selected, (dialog, which) -> {
                    selectedIndex[0] = which;
                })
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    DistanceArea chosen = options.get(selectedIndex[0]);
                    if (chosen.id == data.user.companyBusinessAreaId) return;
                    updateServiceArea(activity, profileApi, userService, data.user, chosen, onUpdated);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void updateServiceArea(
            Activity activity,
            ProfileApi profileApi,
            UserService userService,
            UserProfile user,
            DistanceArea chosen,
            Runnable onUpdated
    ) {
        JsonObject request = new JsonObject();
        request.addProperty("companyBusinessAreaId", chosen.id);
        request.addProperty("companyBusinessArea", chosen.value);

        profileApi.updateServiceArea(request)
                .compose(Rx.applySchedulers())
                .compose(ProgressDialog.create(activity))
                .subscribe(
                        ignored -> { },
                        error -> {
                            if (!isUsable(activity)) return;
                            if (error instanceof HttpException && ((HttpException) error).code() == 401) {
                                ApiErrorDialogHelper.show(activity, error);
                            } else {
                                updateViaLegacyProfile(activity, profileApi, userService, user, chosen, onUpdated);
                            }
                        },
                        () -> refreshProfileAndNotify(activity, userService, chosen, onUpdated)
                );
    }

    private static void updateViaLegacyProfile(
            Activity activity,
            ProfileApi profileApi,
            UserService userService,
            UserProfile user,
            DistanceArea chosen,
            Runnable onUpdated
    ) {
        List<SimpleServiceModel> services = new ArrayList<>();
        if (user.providedServices != null) {
            for (ServiceModel service : user.providedServices) {
                if (service != null && !TextUtils.isEmpty(service.serviceId)) {
                    services.add(new SimpleServiceModel(service.serviceId.trim()));
                }
            }
        }

        UpdateUserApiModel base = new UpdateUserApiModel(
                user.name, user.lastName, user.email, user.street, user.number,
                user.postalCode, user.city, user.countryId, user.phone
        );
        UpdateProviderApiModel request = new UpdateProviderApiModel(
                base, user.companyName, user.nip, user.companyDescription, chosen.id, services
        );

        profileApi.updateProviderUserData(request)
                .compose(Rx.applySchedulers())
                .compose(ProgressDialog.create(activity))
                .subscribe(
                        ignored -> { },
                        error -> {
                            if (isUsable(activity)) ApiErrorDialogHelper.show(activity, error);
                        },
                        () -> refreshProfileAndNotify(activity, userService, chosen, onUpdated)
                );
    }

    private static void refreshProfileAndNotify(
            Activity activity,
            UserService userService,
            DistanceArea chosen,
            Runnable onUpdated
    ) {
        userService.getProfileFromApi()
                .compose(Rx.applySchedulers())
                .subscribe(
                        user -> finish(activity, chosen, onUpdated),
                        error -> finish(activity, chosen, onUpdated)
                );
    }

    private static void finish(Activity activity, DistanceArea chosen, Runnable onUpdated) {
        if (!isUsable(activity)) return;
        Toast.makeText(
                activity,
                activity.getString(R.string.service_area_updated, chosen.value),
                Toast.LENGTH_LONG
        ).show();
        if (onUpdated != null) onUpdated.run();
    }

    private static boolean isUsable(Activity activity) {
        return activity != null && !activity.isFinishing()
                && (android.os.Build.VERSION.SDK_INT < 17 || !activity.isDestroyed());
    }
}

package pl.mobilemanagement.izarzadca.common.notification;

import android.content.Context;
import android.widget.Toast;

import pl.mobilemanagement.izarzadca.R;

public final class ServiceAreaNotificationHelper {
    private ServiceAreaNotificationHelper() {}
    public static void showUpdated(Context context, String areaName) {
        Toast.makeText(context, context.getString(R.string.notif_service_area_updated, areaName), Toast.LENGTH_LONG).show();
    }
}

package pl.mobilemanagement.izarzadca.common.notification.api;

public class Device {
    public final String handle;
    public final String deviceId;
    public final boolean isActive;
    public final String platform = "Android";
    public final String operatingSystemVersion;
    public final String serviceAppVersion;
    public final String language;

    public Device(String handle, String deviceId, boolean isActive,
                  String operatingSystemVersion, String serviceAppVersion, String language) {
        this.handle = handle;
        this.deviceId = deviceId;
        this.isActive = isActive;
        this.operatingSystemVersion = operatingSystemVersion;
        this.serviceAppVersion = serviceAppVersion;
        this.language = language;
    }
}

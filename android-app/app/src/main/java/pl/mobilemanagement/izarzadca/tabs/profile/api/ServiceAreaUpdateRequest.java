package pl.mobilemanagement.izarzadca.tabs.profile.api;

import com.google.gson.annotations.Expose;

public final class ServiceAreaUpdateRequest {
    @Expose public final long companyBusinessAreaId;
    @Expose public final String companyBusinessArea;

    public ServiceAreaUpdateRequest(long id, String name) {
        this.companyBusinessAreaId = id;
        this.companyBusinessArea = name;
    }
}

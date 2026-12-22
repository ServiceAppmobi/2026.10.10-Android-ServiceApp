package pl.mobilemanagement.izarzadca.tabs.profile.creditcard.create.model;

import com.google.gson.annotations.SerializedName;

public class StripeSetupIntentModel {
    @SerializedName("setupIntentClientSecret")
    public String setupIntentClientSecret;

    @SerializedName("clientSecret")
    public String clientSecret;

    @SerializedName("customerId")
    public String customerId;

    @SerializedName("ephemeralKey")
    public String ephemeralKey;

    @SerializedName("ephemeralKeySecret")
    public String ephemeralKeySecret;

    public String getClientSecret() {
        return setupIntentClientSecret != null ? setupIntentClientSecret : clientSecret;
    }

    public String getEphemeralKey() {
        return ephemeralKey != null ? ephemeralKey : ephemeralKeySecret;
    }
}

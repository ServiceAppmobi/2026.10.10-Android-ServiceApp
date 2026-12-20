package pl.mobilemanagement.izarzadca.tabs.profile.promote.api;

import com.google.gson.JsonObject;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import rx.Observable;

/** Existing ServiceApp WebService promotion contract. Uses the authenticated Retrofit client. */
public interface PromotionApi {

    @GET("Payment/promotion-policy")
    Observable<JsonObject> getPromotionPolicy();

    @GET("Payment/promotion-audience")
    Observable<JsonObject> getPromotionAudience(@Query("serviceId") String serviceId);

    @POST("Payment/promotion-quote")
    Observable<JsonObject> getPromotionQuote(@Body JsonObject request);

    @POST("Payment/promotion-checkout")
    Observable<JsonObject> createPromotionCheckout(@Body JsonObject request);

    @POST("Payment/promotion-campaign/{campaignId}/verify")
    Observable<JsonObject> verifyPromotionCampaign(@Path("campaignId") String campaignId);

    @POST("Payment/promotion-campaign/{campaignId}/cancel")
    Observable<JsonObject> cancelPromotionCampaign(@Path("campaignId") String campaignId);

    @POST("PixPayment/PromotionPix")
    Observable<JsonObject> createPromotionPix(@Body JsonObject request);
}

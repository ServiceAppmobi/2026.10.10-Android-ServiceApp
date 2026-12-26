package pl.mobilemanagement.izarzadca.tabs.profile.promote.api;

import com.google.gson.JsonObject;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import rx.Observable;

/** Client for the authenticated .NET 10 mobile API promotion contract. */
public interface PromotionApi {
    @GET("Payment/promotion-policy")
    Observable<JsonObject> getPromotionPolicy();

    @GET("Payment/promotion-audience")
    Observable<JsonObject> getPromotionAudience(@Query("radius") double radiusKm);

    @POST("Payment/create-promotion-payment-intent")
    Observable<JsonObject> createPromotionPaymentIntent(@Body JsonObject request);

    @POST("Payment/promotion-campaign/{campaignId}/verify")
    Observable<JsonObject> verifyPromotionCampaign(@Path("campaignId") String campaignId);

    @POST("Payment/promotion-campaign/{campaignId}/cancel")
    Observable<JsonObject> cancelPromotionCampaign(@Path("campaignId") String campaignId);

    /** Brazilian one-time PIX checkout for promotion campaigns. */
    @POST("PixPayment/PromotionPix")
    Observable<JsonObject> createPromotionPix(@Body JsonObject request);

}

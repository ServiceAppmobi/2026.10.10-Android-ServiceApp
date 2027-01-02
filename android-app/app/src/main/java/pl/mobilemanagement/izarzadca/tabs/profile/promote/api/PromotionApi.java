package pl.mobilemanagement.izarzadca.tabs.profile.promote.api;

import com.google.gson.JsonObject;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;
import rx.Observable;

/** Client for the authenticated .NET 10 mobile API promotion contract. */
public interface PromotionApi {
    @GET("Payment/promotion-policy")
    Observable<JsonObject> getPromotionPolicy();

    @GET("Payment/promotion-audience")
    Observable<JsonObject> getPromotionAudience(@Query("radius") double radiusKm);

    @POST("Payment/promotion-quote")
    Observable<JsonObject> getPromotionQuote(@Body JsonObject request);

    @POST("Payment/create-promotion-payment-intent")
    Observable<JsonObject> createPromotionPaymentIntent(@Body JsonObject request);

    /** Verify and dispatch a paid promotion using the existing .NET 10 contract. */
    @POST("Payment/verify-promotion-payment")
    Observable<JsonObject> verifyPromotionPayment(@Body JsonObject request);

    @POST("Payment/cancel-promotion-payment")
    Observable<JsonObject> cancelPromotionPayment(@Body JsonObject request);

}


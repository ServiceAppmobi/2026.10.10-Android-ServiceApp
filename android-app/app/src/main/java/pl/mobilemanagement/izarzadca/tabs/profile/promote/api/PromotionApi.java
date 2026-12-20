package pl.mobilemanagement.izarzadca.tabs.profile.promote.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;
import rx.Observable;

/** Client for promotion routes implemented by the deployed legacy ServiceApp WebService. */
public interface PromotionApi {
    @GET("Service/GetPromotionRecipients")
    Observable<JsonArray> getPromotionRecipients(@Query("radius") double radiusKm,
                                                  @Query("maxRecipients") int maxRecipients);

    @POST("Payment/create-promotion-payment-intent")
    Observable<JsonObject> createPromotionPaymentIntent(@Body JsonObject request);
}

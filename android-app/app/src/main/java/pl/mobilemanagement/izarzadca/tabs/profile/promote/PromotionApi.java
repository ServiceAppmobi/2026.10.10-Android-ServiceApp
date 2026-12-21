package pl.mobilemanagement.izarzadca.tabs.profile.promote;

import com.google.gson.JsonObject;

import java.util.Map;

import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.Response;
import rx.Observable;

public interface PromotionApi {
    @GET("Payment/promotion-policy")
    Observable<JsonObject> getPolicy();

    @GET("Payment/promotion-audience")
    Observable<JsonObject> getAudience();

    @POST("Payment/promotion-quote")
    Observable<JsonObject> getQuote(@Body Map<String, Object> body);

    @POST("Payment/promotion-checkout")
    Observable<JsonObject> checkout(@Body Map<String, Object> body);

    @POST("Payment/promotion-campaign/{id}/verify")
    Observable<Response<JsonObject>> verify(@Path("id") String campaignId);

    @POST("Payment/promotion-campaign/{id}/cancel")
    Observable<Response<JsonObject>> cancel(@Path("id") String campaignId);

    @POST("PixPayment/PromotionPix")
    Observable<JsonObject> createPix(@Body Map<String, Object> body);
}

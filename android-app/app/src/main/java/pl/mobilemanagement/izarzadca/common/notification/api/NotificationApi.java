package pl.mobilemanagement.izarzadca.common.notification.api;

import retrofit2.http.Body;
import com.google.gson.JsonObject;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;
import rx.Observable;

public interface NotificationApi {
    @POST("Notifications/RegisterOrUpdateDevice")
    Observable<Void> registerOrUpdateDevice(@Body Device device);

    @GET("NotificationInbox/GetInbox")
    Observable<NotificationInboxResponse> getInbox(@Query("page") int page, @Query("pageSize") int pageSize);

    @POST("NotificationInbox/MarkRead")
    Observable<Void> markRead(@Query("notificationId") String notificationId);

    @GET("NotificationInbox/GetPromotion")
    Observable<JsonObject> getPromotion(@Query("notificationId") String notificationId);

    @POST("NotificationInbox/RequestPromotion")
    Observable<JsonObject> requestPromotion(@Body JsonObject request);

    @GET("Community/CheckIfCommunityMember")
    Observable<Boolean> checkIfCommunityMember();
}

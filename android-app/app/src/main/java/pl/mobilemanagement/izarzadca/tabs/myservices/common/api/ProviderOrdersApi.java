package pl.mobilemanagement.izarzadca.tabs.myservices.common.api;

import java.util.List;
import com.google.gson.annotations.SerializedName;
import java.util.Map;

import pl.mobilemanagement.izarzadca.common.model.api.BraintreeCheckoutRequest;
import pl.mobilemanagement.izarzadca.common.model.api.BraintreeCheckoutResult;
import pl.mobilemanagement.izarzadca.common.model.api.BeginPaymentRequest;
import pl.mobilemanagement.izarzadca.common.model.api.BraintreeToken;
import pl.mobilemanagement.izarzadca.common.model.api.OrderId;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.CompleteOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.DuringOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model.PendingOrderDetailsApiModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.during.model.DuringServiceOrder;
import pl.mobilemanagement.izarzadca.tabs.myservices.ended.model.CompletedOrderService;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentInformationModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentMethodsModel;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.PendingServiceOrder;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentAnswer;
import pl.mobilemanagement.izarzadca.tabs.myservices.pending.model.StripePaymentModel;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import rx.Observable;

public interface ProviderOrdersApi {

    @GET("Provider/GetPendingOrders")
    Observable<List<PendingServiceOrder>> getPendingOrders();

    @GET("Provider/GetAcceptedOrders")
    Observable<List<DuringServiceOrder>> getAcceptedOrders();

    @GET("Provider/GetCompletedOrders")
    Observable<List<CompletedOrderService>> getCompletedOrders();

    @POST("Provider/GetAcceptedOrderDetails")
    Observable<DuringOrderDetailsApiModel> getDuringOrderDetails(@Body OrderId orderId);

    @POST("Provider/GetPendingOrderDetails")
    Observable<PendingOrderDetailsApiModel> getPendingOrderDetails(@Body OrderId orderId);

    @POST("Provider/GetCompletedOrderDetails")
    Observable<CompleteOrderDetailsApiModel> getCompletedOrderDetails(@Body OrderId orderId);

    @POST("Account/add")
    Observable<Void> addUserToStripe();

    @GET("Payment/list-payment-methods")
    Observable<StripePaymentMethodsModel> getPaymentMethodsList();

    @GET("Payment/info-credit-card")
    Observable<StripePaymentInformationModel> getPaymentInfo();

    @POST("Payment/use-payment-intent/{paymentIntentId}")
    Observable<StripePaymentAnswer> payUsingPaymentMethod(@Path("paymentIntentId") String paymentIntentId);

    @POST("Payment/create-payment-intent")
    Observable<StripePaymentModel> getStripePaymentInformation(@Body BeginPaymentRequest request);

    @POST("Provider/RejectOrder")
    Observable<Void> rejectOrder(@Body OrderId orderId);

    @POST("Provider/AcceptOrder")
    Observable<Void> acceptOrder(@Body OrderId orderId);

    @POST("Provider/MarkOrderAsPaid")
    Observable<Void> markOrderAsPaid(@Body OrderId orderId);

    @GET("Checkout/GetClientToken")
    Observable<BraintreeToken> getBraintreeToken(@Query("customerId") String customerId);

    @POST("Checkout/Checkout")
    Observable<BraintreeCheckoutResult> checkoutBraintree(@Body BraintreeCheckoutRequest request);

    // Current iOS order-acceptance payment contract: Stripe PaymentSheet + Brazilian PIX.
    @POST("Provider/AcceptanceCheckout")
    Observable<AcceptanceCheckoutResponse> acceptanceCheckout(@Body OrderId orderId);

    @POST("Provider/VerifyAcceptance")
    Observable<AcceptanceVerifyResponse> verifyAcceptance(@Body AcceptanceVerifyRequest request);

    @POST("Provider/CancelAcceptance")
    Observable<Void> cancelAcceptance(@Body AcceptanceVerifyRequest request);

    @POST("PixPayment/AcceptancePix")
    Observable<AcceptancePixResponse> createAcceptancePix(@Body AcceptancePixRequest request);

    @GET("Checkout/GetBraintreeTransactionHistory")
    Observable<List<Map<String, Object>>> getBraintreeTransactionHistory(@Query("customerId") String customerId);

    class AcceptanceCheckoutResponse {
        public Boolean paymentRequired;
        public String status;
        public String acceptanceId;
        public String id;
        public String clientSecret;
        public String paymentIntentClientSecret;
        public String publishableKey;
        public String currency;
        public Integer totalAmountMinor;
        public Integer amountCents;
        public Integer amount;
        public String customerId;
        public String stripeCustomerId;
        public String ephemeralKeySecret;
        public String ephemeralKey;
        public String customerEphemeralKeySecret;
        public String customerSessionClientSecret;
        public Object customer;

        public String resolvedAcceptanceId() {
            return acceptanceId != null && !acceptanceId.isEmpty() ? acceptanceId : id;
        }

        public String resolvedClientSecret() {
            return clientSecret != null && !clientSecret.isEmpty() ? clientSecret : paymentIntentClientSecret;
        }

        public String resolvedCustomerId() {
            if (customer instanceof Map) {
                Object nestedId = ((Map<?, ?>) customer).get("id");
                if (nestedId != null) return String.valueOf(nestedId);
            } else if (customer instanceof String) {
                return (String) customer;
            }
            if (customerId != null) return customerId;
            return stripeCustomerId;
        }

        public String resolvedEphemeralKey() {
            if (customer instanceof Map) {
                Object nestedKey = ((Map<?, ?>) customer).get("ephemeralKeySecret");
                if (nestedKey != null) return String.valueOf(nestedKey);
            }
            if (ephemeralKeySecret != null) return ephemeralKeySecret;
            if (ephemeralKey != null) return ephemeralKey;
            return customerEphemeralKeySecret;
        }
    }

    class AcceptanceVerifyRequest {
        public String id;
        public String acceptanceId;
        public AcceptanceVerifyRequest(String id, String acceptanceId) {
            this.id = id;
            this.acceptanceId = acceptanceId;
        }
    }

    class AcceptancePixRequest {
        public String id;
        public String acceptanceId;
        public String payerName;
        public String payerEmail;
        public String taxId;
        public AcceptancePixRequest(String id, String acceptanceId, String payerName, String payerEmail, String taxId) {
            this.id = id;
            this.acceptanceId = acceptanceId;
            this.payerName = payerName;
            this.payerEmail = payerEmail;
            this.taxId = taxId;
        }
    }

    class AcceptancePixResponse {
        public String status;
        public String pixCode;
    }

    class AcceptanceVerifyResponse {
        public String status;
        public Boolean paid;
        public Boolean accepted;
    }
}

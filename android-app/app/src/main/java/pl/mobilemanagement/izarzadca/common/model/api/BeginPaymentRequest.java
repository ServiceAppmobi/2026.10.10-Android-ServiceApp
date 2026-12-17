package pl.mobilemanagement.izarzadca.common.model.api;

import com.google.gson.annotations.Expose;
import com.google.gson.annotations.SerializedName;

/**
 * Body for POST Payment/create-payment-intent.
 * Backend BeginPaymentRequest requires a non-empty OrderId Guid;
 * the existing OrderId model serializes as {"Id": ...} and does not bind to it.
 */
public class BeginPaymentRequest {
    @Expose
    @SerializedName("OrderId")
    public String orderId;

    public BeginPaymentRequest(String orderId) {
        this.orderId = orderId;
    }
}

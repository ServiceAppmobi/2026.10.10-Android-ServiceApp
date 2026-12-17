package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;
import java.util.List;

/**
 * GET Finance/GetFinances payload: apartment balance and advance
 * payments (Balance tab) plus all payments for the apartment
 * (Payments tab), scoped server-side to the logged user.
 *
 * Dates stay Strings on purpose: the app Gson is configured with
 * "dd-MM-yyyy HH:mm:ss" (ApplicationModule), while this endpoint
 * sends ISO date-times, so Date fields would fail to parse.
 * FinanceFormat parses the strings safely for display.
 * Amounts are JSON numbers; only lastRent.amount is a preformatted
 * string with no currency field of its own, so FinanceFormat
 * reformats it into the apartment currency/country above.
 */
public class Finances implements Serializable {
    @SerializedName("apartmentId")
    public String apartmentId;

    @SerializedName("apartmentName")
    public String apartmentName;

    @SerializedName("balanceAmount")
    public Double balanceAmount;

    @SerializedName("currency")
    public String currency;

    // Property country (e.g. "IE", "BR"); decides the currency
    // when the currency code is missing or invalid.
    @SerializedName(value = "country", alternate = {"countryCode"})
    public String country;

    @SerializedName("balance")
    public String balance;

    @SerializedName("lastRent")
    public LastRent lastRent;

    @SerializedName("advancePayments")
    public List<AdvancePayment> advancePayments;

    @SerializedName("payments")
    public List<ApartmentPayment> payments;

    public static class LastRent implements Serializable {
        @SerializedName("amount")
        public String amount;

        @SerializedName("createDate")
        public String createDate;

        @SerializedName("paymentDate")
        public String paymentDate;
    }

    public static class AdvancePayment implements Serializable {
        @SerializedName("amount")
        public Double amount;

        @SerializedName("currency")
        public String currency;

        @SerializedName("paymentDate")
        public String paymentDate;

        @SerializedName("issuedDate")
        public String issuedDate;

        @SerializedName("dueDate")
        public String dueDate;

        @SerializedName("paymentDays")
        public Integer paymentDays;

        @SerializedName("status")
        public String status;
    }

    public static class ApartmentPayment implements Serializable {
        @SerializedName("amount")
        public Double amount;

        @SerializedName("currency")
        public String currency;

        @SerializedName("date")
        public String date;

        @SerializedName("payerName")
        public String payerName;

        @SerializedName("paymentType")
        public String paymentType;
    }
}

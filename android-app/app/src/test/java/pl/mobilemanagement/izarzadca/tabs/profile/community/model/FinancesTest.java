package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.junit.Test;

import java.util.TimeZone;

/**
 * Finance/GetFinances parsing/formatting: ISO dates must survive
 * the app Gson date format ("dd-MM-yyyy HH:mm:ss") because the
 * model keeps them as strings, and missing values must not crash.
 */
public class FinancesTest {

    // Same date format ApplicationModule gives the app Gson.
    private final Gson gson = new GsonBuilder()
            .setDateFormat("dd-MM-yyyy' 'HH:mm:ss")
            .create();

    @Test
    public void parsesGetFinancesPayload() {
        String json = "{"
                + "\"apartmentId\":\"abc\","
                + "\"apartmentName\":\"A1\","
                + "\"balanceAmount\":-123.4,"
                + "\"currency\":\"PLN\","
                + "\"balance\":\"-123.40 PLN\","
                + "\"lastRent\":{\"amount\":\"500.00 PLN\","
                + "\"createDate\":\"2026-11-01T00:00:00\","
                + "\"paymentDate\":\"2026-11-15T00:00:00\"},"
                + "\"advancePayments\":[{"
                + "\"amount\":500,\"currency\":\"PLN\","
                + "\"paymentDate\":\"2026-11-15T00:00:00\","
                + "\"issuedDate\":\"2026-11-01T00:00:00\","
                + "\"dueDate\":null,\"paymentDays\":14,\"status\":\"Issued\"}],"
                + "\"payments\":[{"
                + "\"amount\":250.5,\"currency\":\"PLN\","
                + "\"date\":\"2026-11-10T12:30:00\","
                + "\"payerName\":\"Jan Kowalski\",\"paymentType\":\"Transfer\"}]"
                + "}";

        Finances finances = gson.fromJson(json, Finances.class);

        assertEquals("-123.40 PLN", FinanceFormat.formattedBalance(finances));
        assertEquals("500.00 PLN", finances.lastRent.amount);
        assertEquals(1, finances.advancePayments.size());
        assertEquals("500.00 PLN", FinanceFormat.formatAmount(
                finances.advancePayments.get(0).amount,
                finances.advancePayments.get(0).currency));
        assertNull(finances.advancePayments.get(0).dueDate);
        assertEquals(1, finances.payments.size());
        assertEquals("Jan Kowalski", finances.payments.get(0).payerName);
        assertEquals("250.50 PLN", FinanceFormat.formatAmount(
                finances.payments.get(0).amount,
                finances.payments.get(0).currency));
    }

    @Test
    public void formatsIsoAndLegacyDates() {
        assertEquals("2026-11-15 00:00:00",
                FinanceFormat.formatDate("2026-11-15T00:00:00"));
        assertEquals("2026-11-15 00:00:00",
                FinanceFormat.formatDate("2026-11-15"));
        assertEquals("2026-11-15 10:20:30",
                FinanceFormat.formatDate("15-11-2026 10:20:30"));
        // 7 fractional digits must not overflow into the seconds.
        assertEquals("2026-11-15 10:20:30",
                FinanceFormat.formatDate("2026-11-15T10:20:30.1234567"));
    }

    @Test
    public void formatsOffsetDatesInLocalTime() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"));
            assertEquals("2026-11-15 01:00:00",
                    FinanceFormat.formatDate("2026-11-15T00:00:00Z"));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    public void balanceUsesApiCurrencySymbol() {
        // Ireland property: EUR from the API, never a hardcoded code.
        Finances ie = gson.fromJson(
                "{\"balanceAmount\":123.4,\"currency\":\"EUR\",\"country\":\"IE\"}",
                Finances.class);
        assertEquals("IE", ie.country);
        assertEquals("123.40 \u20AC", FinanceFormat.formattedBalance(ie));

        // Brazil property: BRL, lowercase code as sent is accepted.
        Finances br = gson.fromJson(
                "{\"balanceAmount\":-50,\"currency\":\"brl\",\"country\":\"BR\"}",
                Finances.class);
        assertEquals("-50.00 R$", FinanceFormat.formattedBalance(br));
    }

    @Test
    public void countryDecidesWhenCurrencyMissingOrInvalid() {
        assertEquals("10.00 \u20AC", FinanceFormat.formatAmount(10.0, null, "IE"));
        assertEquals("10.00 R$", FinanceFormat.formatAmount(10.0, "", "BR"));
        assertEquals("10.00 \u20AC", FinanceFormat.formatAmount(10.0, "EURO", "ie"));
        assertEquals("10.00 R$", FinanceFormat.formatAmount(10.0, null, "Brazil"));
        assertEquals("10.00 \u20AC", FinanceFormat.formatAmount(10.0, null, "Ireland"));
    }

    @Test
    public void countryWinsOverFallbackCurrency() {
        // Backend sends its global fallback currency (CAD) plus the
        // property country when it cannot map the country: the
        // balance belongs to the property's country, not the
        // fallback. The API sends country and countryCode together.
        Finances ie = gson.fromJson(
                "{\"balanceAmount\":123.4,\"currency\":\"CAD\","
                        + "\"country\":\"Irlandia\",\"countryCode\":\"IE\"}",
                Finances.class);
        assertEquals("Irlandia", ie.country);
        assertEquals("IE", ie.countryCode);
        assertEquals("123.40 \u20AC", FinanceFormat.formattedBalance(ie));

        // Same with the country name only, in Polish or Portuguese.
        assertEquals("10.00 \u20AC",
                FinanceFormat.formatAmount(10.0, "CAD", "Irlandia"));
        assertEquals("10.00 R$",
                FinanceFormat.formatAmount(10.0, "CAD", "Brasil"));
        // No country sent: the API currency still decides.
        assertEquals("10.00 CA$",
                FinanceFormat.formatAmount(10.0, "CAD", null));
    }

    @Test
    public void missingOrInvalidCurrencyDegradesGracefully() {
        // Invalid code with no country: raw code text, no crash.
        assertEquals("10.00 EURO", FinanceFormat.formatAmount(10.0, "EURO", null));
        assertEquals("10.00 EURO", FinanceFormat.formatAmount(10.0, "EURO", "XX"));
        // Nothing usable at all: bare amount, no invented currency.
        assertEquals("10.00", FinanceFormat.formatAmount(10.0, null, null));
        assertEquals("10.00", FinanceFormat.formatAmount(10.0, " ", "not-a-country"));
        assertEquals("-", FinanceFormat.formatAmount(null, "EUR", "IE"));
    }

    @Test
    public void advanceAndPaymentRowsShareApartmentCurrency() {
        // Apartment currency wins over a stale row currency.
        assertEquals("500.00 \u20AC", FinanceFormat.formatApartmentAmount(
                500.0, "PLN", "EUR", "IE"));
        assertEquals("500.00 R$", FinanceFormat.formatApartmentAmount(
                500.0, null, null, "BR"));
        // Row currency only fills in when the apartment gives none.
        assertEquals("500.00 R$", FinanceFormat.formatApartmentAmount(
                500.0, "BRL", null, null));
        assertEquals("500.00", FinanceFormat.formatApartmentAmount(
                500.0, null, null, null));
    }

    @Test
    public void preformattedAmountReformattedToApartmentCurrency() {
        // lastRent/balance strings must not leak their own currency.
        assertEquals("500.00 \u20AC", FinanceFormat.formatPreformattedAmount(
                "500.00 PLN", "EUR", "IE"));
        assertEquals("-123.40 R$", FinanceFormat.formatPreformattedAmount(
                "-123,40 PLN", null, "BR"));
        // No apartment currency/country: shown as sent.
        assertEquals("500.00 PLN", FinanceFormat.formatPreformattedAmount(
                "500.00 PLN", null, null));
        assertEquals("-", FinanceFormat.formatPreformattedAmount(
                null, "EUR", "IE"));
        assertEquals("not-a-number", FinanceFormat.formatPreformattedAmount(
                "not-a-number", "EUR", "IE"));
    }

    @Test
    public void advanceRowShowsPaymentIssuedAndStatus() {
        Finances finances = gson.fromJson(
                "{\"advancePayments\":[{\"amount\":500,\"currency\":\"EUR\","
                        + "\"paymentDate\":\"2026-11-15T00:00:00\","
                        + "\"issuedDate\":\"2026-11-01T00:00:00\","
                        + "\"status\":\"Issued\"}]}",
                Finances.class);
        assertEquals("2026-11-15 00:00:00\nIssued: 2026-11-01 00:00:00\nStatus: Issued",
                FinanceFormat.formatAdvanceRowText(
                        finances.advancePayments.get(0), "Issued", "Status"));
        assertEquals("-", FinanceFormat.formatAdvanceRowText(
                null, "Issued", "Status"));

        Finances.AdvancePayment bare = new Finances.AdvancePayment();
        bare.paymentDate = "2026-11-15T00:00:00";
        assertEquals("2026-11-15 00:00:00",
                FinanceFormat.formatAdvanceRowText(bare, "Issued", "Status"));
    }

    @Test
    public void missingValuesDoNotCrash() {
        assertEquals("-", FinanceFormat.formatDate(null));
        assertEquals("-", FinanceFormat.formatDate(""));
        assertEquals("not-a-date", FinanceFormat.formatDate("not-a-date"));
        assertEquals("-", FinanceFormat.formatAmount(null, "PLN"));
        assertEquals("10.00", FinanceFormat.formatAmount(10.0, null));
        assertEquals("-", FinanceFormat.formattedBalance(null));

        Finances finances = gson.fromJson(
                "{\"balanceAmount\":null,\"balance\":\"7.00 PLN\","
                        + "\"advancePayments\":null,\"payments\":null}",
                Finances.class);
        assertEquals("7.00 PLN", FinanceFormat.formattedBalance(finances));
        assertTrue(finances.advancePayments == null);
        assertTrue(finances.payments == null);
    }
}

package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Monthly Finances chart aggregation (Meters parity): last
 * 3/6/12 months of Advance or Payments from Finance/GetFinances,
 * summed per calendar month, with the other series alongside for
 * the tap-a-bar detail.
 */
public class FinanceChartTest {

    private static Finances.AdvancePayment advance(Double amount, String paymentDate) {
        Finances.AdvancePayment payment = new Finances.AdvancePayment();
        payment.amount = amount;
        payment.paymentDate = paymentDate;
        return payment;
    }

    private static Finances.ApartmentPayment payment(Double amount, String date) {
        Finances.ApartmentPayment payment = new Finances.ApartmentPayment();
        payment.amount = amount;
        payment.date = date;
        return payment;
    }

    private static Finances finances() {
        Finances finances = new Finances();
        finances.currency = "EUR";
        finances.country = "IE";
        finances.advancePayments = Arrays.asList(
                advance(500.0, "2026-11-15T00:00:00"),
                advance(500.0, "2026-10-15T00:00:00"),
                advance(450.0, "2026-09-15T00:00:00"),
                advance(450.0, "2026-08-15T00:00:00"));
        finances.payments = Arrays.asList(
                payment(250.5, "2026-11-10T12:30:00"),
                payment(249.5, "2026-11-20T12:30:00"),
                payment(500.0, "2026-10-05T12:30:00"));
        return finances;
    }

    @Test
    public void advanceMonthlySumsWithPaymentsAlongside() {
        List<FinanceChart.Month> months =
                FinanceChart.monthly(finances(), true, 3);

        assertEquals(3, months.size());
        assertEquals(2026, months.get(0).year);
        assertEquals(9, months.get(0).month);
        assertEquals(450.0, months.get(0).total, 0.001);
        assertEquals(0.0, months.get(0).otherTotal, 0.001);
        assertEquals(11, months.get(2).month);
        assertEquals(500.0, months.get(2).total, 0.001);
        assertEquals(1, months.get(2).count);
        // November payments are the detail line next to Advance.
        assertEquals(500.0, months.get(2).otherTotal, 0.001);
        assertEquals(2, months.get(2).otherCount);
    }

    @Test
    public void paymentsMonthlyWindowEndsAtNewestPayment() {
        List<FinanceChart.Month> months =
                FinanceChart.monthly(finances(), false, 6);

        assertEquals(6, months.size());
        assertEquals(6, months.get(0).month);
        assertEquals(0.0, months.get(0).total, 0.001);
        assertEquals(11, months.get(5).month);
        assertEquals(500.0, months.get(5).total, 0.001);
        assertEquals(500.0, months.get(5).otherTotal, 0.001);
    }

    @Test
    public void twelveMonthsCrossYearBoundary() {
        Finances finances = new Finances();
        finances.advancePayments = Collections.singletonList(
                advance(100.0, "2026-02-15T00:00:00"));
        finances.payments = Collections.emptyList();

        List<FinanceChart.Month> months =
                FinanceChart.monthly(finances, true, 12);

        assertEquals(12, months.size());
        assertEquals(2025, months.get(0).year);
        assertEquals(3, months.get(0).month);
        assertEquals(2026, months.get(11).year);
        assertEquals(2, months.get(11).month);
        assertEquals(100.0, months.get(11).total, 0.001);
    }

    @Test
    public void advanceFallsBackToIssuedDate() {
        Finances finances = new Finances();
        Finances.AdvancePayment payment = advance(300.0, null);
        payment.issuedDate = "2026-11-01T00:00:00";
        finances.advancePayments = Collections.singletonList(payment);

        List<FinanceChart.Month> months =
                FinanceChart.monthly(finances, true, 3);

        assertEquals(11, months.get(2).month);
        assertEquals(300.0, months.get(2).total, 0.001);
    }

    @Test
    public void nullAndBrokenEntriesAreSkipped() {
        Finances finances = new Finances();
        finances.advancePayments = Arrays.asList(
                null,
                advance(null, "2026-11-15T00:00:00"),
                advance(500.0, "not-a-date"),
                advance(500.0, "2026-11-15T00:00:00"));
        finances.payments = null;

        List<FinanceChart.Month> months =
                FinanceChart.monthly(finances, true, 3);

        assertEquals(3, months.size());
        assertEquals(500.0, months.get(2).total, 0.001);
        assertEquals(1, months.get(2).count);
        assertEquals(0.0, months.get(2).otherTotal, 0.001);
    }

    @Test
    public void emptyFinancesStillReturnsZeroBars() {
        assertEquals(3, FinanceChart.monthly(null, true, 3).size());
        assertEquals(6, FinanceChart.monthly(new Finances(), false, 6).size());
        assertEquals(12, FinanceChart.monthly(new Finances(), true, 12).size());
        assertEquals(0.0,
                FinanceChart.monthly(null, true, 3).get(2).total, 0.001);
    }
}

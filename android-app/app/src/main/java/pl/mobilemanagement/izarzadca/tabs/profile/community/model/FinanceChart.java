package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
 * Monthly bar-chart aggregation for the Finances (Balance) tab,
 * mirroring the Meters chart: the last 3/6/12 months of either
 * advance payments or payments from Finance/GetFinances, summed
 * per calendar month. Pure Java so it can be unit tested without
 * Android; amounts stay raw numbers here and the caller formats
 * them with the apartment currency/country from the payload.
 *
 * The window ends at the newest month that has data in the
 * selected series (so older CRM data still shows bars instead of
 * an empty current window), or at the current month when the
 * series is empty. Months without entries are kept as zero bars.
 * Each bucket also carries the other series' total/count for the
 * same month, which the tap-a-bar detail line shows, like Meters
 * shows usage next to cost.
 */
public final class FinanceChart {

    /** One calendar month of the chart. */
    public static final class Month {
        public final int year;
        /** 1-12. */
        public final int month;
        public double total;
        public int count;
        public double otherTotal;
        public int otherCount;

        Month(int year, int month) {
            this.year = year;
            this.month = month;
        }
    }

    private FinanceChart() {
    }

    /**
     * Last {@code months} calendar months of advance payments
     * ({@code advance} true) or payments, oldest first.
     * Null finances/lists/entries, missing amounts and unparseable
     * dates are skipped instead of crashing.
     */
    public static List<Month> monthly(Finances finances, boolean advance, int months) {
        int window = months > 0 ? months : 6;

        List<Entry> selected = entries(finances, advance);
        List<Entry> other = entries(finances, !advance);

        Calendar anchor = Calendar.getInstance();
        anchor.set(Calendar.DAY_OF_MONTH, 1);
        boolean anchored = false;
        for (Entry entry : selected) {
            if (!anchored || entry.year * 12 + entry.month
                    > anchor.get(Calendar.YEAR) * 12 + anchor.get(Calendar.MONTH) + 1) {
                anchor.set(Calendar.YEAR, entry.year);
                anchor.set(Calendar.MONTH, entry.month - 1);
                anchored = true;
            }
        }

        List<Month> result = new ArrayList<>();
        Calendar cursor = (Calendar) anchor.clone();
        cursor.add(Calendar.MONTH, -(window - 1));
        for (int i = 0; i < window; i++) {
            result.add(new Month(cursor.get(Calendar.YEAR),
                    cursor.get(Calendar.MONTH) + 1));
            cursor.add(Calendar.MONTH, 1);
        }

        for (Entry entry : selected) {
            Month bucket = bucket(result, entry);
            if (bucket != null) {
                bucket.total += entry.amount;
                bucket.count++;
            }
        }
        for (Entry entry : other) {
            Month bucket = bucket(result, entry);
            if (bucket != null) {
                bucket.otherTotal += entry.amount;
                bucket.otherCount++;
            }
        }
        return result;
    }

    private static Month bucket(List<Month> months, Entry entry) {
        for (Month month : months) {
            if (month.year == entry.year && month.month == entry.month) {
                return month;
            }
        }
        return null;
    }

    private static final class Entry {
        final int year;
        final int month;
        final double amount;

        Entry(Date date, double amount) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTime(date);
            this.year = calendar.get(Calendar.YEAR);
            this.month = calendar.get(Calendar.MONTH) + 1;
            this.amount = amount;
        }
    }

    private static List<Entry> entries(Finances finances, boolean advance) {
        List<Entry> result = new ArrayList<>();
        if (finances == null) {
            return result;
        }
        if (advance) {
            if (finances.advancePayments != null) {
                for (Finances.AdvancePayment payment : finances.advancePayments) {
                    if (payment == null || payment.amount == null) {
                        continue;
                    }
                    // Same date the Advance list leads with, with
                    // the issued/due dates as fallbacks.
                    Date date = firstDate(payment.paymentDate,
                            payment.issuedDate, payment.dueDate);
                    if (date != null) {
                        result.add(new Entry(date, payment.amount));
                    }
                }
            }
        } else if (finances.payments != null) {
            for (Finances.ApartmentPayment payment : finances.payments) {
                if (payment == null || payment.amount == null) {
                    continue;
                }
                Date date = FinanceFormat.parseDate(payment.date);
                if (date != null) {
                    result.add(new Entry(date, payment.amount));
                }
            }
        }
        return result;
    }

    private static Date firstDate(String... rawDates) {
        for (String rawDate : rawDates) {
            Date date = FinanceFormat.parseDate(rawDate);
            if (date != null) {
                return date;
            }
        }
        return null;
    }
}

package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Null-safe display formatting for the Finance/GetFinances payload.
 * Pure Java so it can be unit tested without Android.
 */
public final class FinanceFormat {

    private static final String DISPLAY_FORMAT = "yyyy-MM-dd HH:mm:ss";

    // ISO date-times with/without offset or fractional seconds first
    // (what GetFinances sends), then the older server formats.
    private static final String[] DATE_PATTERNS = {
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "dd-MM-yyyy HH:mm:ss",
            "yyyy-MM-dd",
            "dd-MM-yyyy"
    };

    private FinanceFormat() {
    }

    /** "123.45 PLN"; "-" when the amount is missing. */
    public static String formatAmount(Double amount, String currency) {
        if (amount == null) {
            return "-";
        }
        String value = String.format(Locale.US, "%.2f", amount);
        if (currency != null && !currency.trim().isEmpty()) {
            return value + " " + currency.trim();
        }
        return value;
    }

    /** Numeric balance with currency, else the preformatted string. */
    public static String formattedBalance(Finances finances) {
        if (finances == null) {
            return "-";
        }
        if (finances.balanceAmount != null) {
            return formatAmount(finances.balanceAmount, finances.currency);
        }
        if (finances.balance != null && !finances.balance.trim().isEmpty()) {
            return finances.balance.trim();
        }
        return "-";
    }

    /**
     * Display date in the format the Finances tabs already used.
     * Unparseable values are shown as sent instead of crashing;
     * missing values show "-".
     */
    public static String formatDate(String rawDate) {
        if (rawDate == null || rawDate.trim().isEmpty()) {
            return "-";
        }
        String text = rawDate.trim();
        // Newtonsoft can send up to 7 fractional digits; SSS reads
        // the whole number as milliseconds, so keep only 3.
        String normalized = text.replaceFirst("(\\.\\d{3})\\d+", "$1");
        for (String pattern : DATE_PATTERNS) {
            SimpleDateFormat parser = new SimpleDateFormat(pattern, Locale.US);
            parser.setLenient(false);
            try {
                Date date = parser.parse(normalized);
                if (date != null) {
                    return new SimpleDateFormat(DISPLAY_FORMAT, Locale.US).format(date);
                }
            } catch (ParseException ignored) {
                // try the next known server format
            }
        }
        return text;
    }
}

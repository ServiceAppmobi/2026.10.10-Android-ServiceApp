package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Currency;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Null-safe display formatting for the Finance/GetFinances payload.
 * Pure Java so it can be unit tested without Android.
 *
 * Currency always comes from the API: the property country first
 * (IE -> EUR, BR -> BRL), then the payload currency code. The
 * country wins over a disagreeing code because the backend sends
 * its globally configured fallback currency (e.g. CAD) when it
 * cannot map the country, and that fallback must not relabel a
 * balance belonging to a property in another country. Nothing
 * is hardcoded; a missing or invalid currency/country degrades to
 * the raw code text, or to the bare amount when there is none.
 */
public final class FinanceFormat {

    private static final String DISPLAY_FORMAT = "yyyy-MM-dd HH:mm:ss";

    // Leading number of a preformatted server amount ("123.45 XXX",
    // "-123,45"), with only currency text allowed after it.
    private static final Pattern PREFORMATTED_AMOUNT = Pattern.compile(
            "^([+-]?\\d+(?:[.,]\\d+)?)\\s*[^\\d]*$");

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

    /** "123.45 €" for EUR; "-" when the amount is missing. */
    public static String formatAmount(Double amount, String currency) {
        return formatAmount(amount, currency, null);
    }

    /**
     * Amount with the apartment currency as a java.util.Currency
     * symbol (EUR -> €, BRL -> R$, PLN -> PLN). The property
     * country decides when sent; otherwise the API currency code
     * does. When neither resolves, the raw currency text is shown,
     * and with no currency text at all just the amount.
     */
    public static String formatAmount(Double amount, String currency, String country) {
        if (amount == null) {
            return "-";
        }
        String value = String.format(Locale.US, "%.2f", amount);
        String label = currencyLabel(currency, country);
        return label.isEmpty() ? value : value + " " + label;
    }

    /**
     * Advance/payment row amount in the apartment currency, so every
     * row matches the Balance tile. The row's own currency is only a
     * fallback when the apartment currency and country give nothing.
     */
    public static String formatApartmentAmount(Double amount, String rowCurrency,
                                               String apartmentCurrency, String country) {
        if (amount == null) {
            return "-";
        }
        String value = String.format(Locale.US, "%.2f", amount);
        String label = currencyLabel(apartmentCurrency, country);
        if (label.isEmpty() || !isValidCurrencyCode(apartmentCurrency)
                && currencyForCountry(country) == null
                && isValidCurrencyCode(rowCurrency)) {
            // Apartment currency unusable but the row carries a real
            // code: prefer that over raw fallback text.
            String rowLabel = currencyLabel(rowCurrency, null);
            if (!rowLabel.isEmpty()) {
                label = rowLabel;
            }
        }
        return label.isEmpty() ? value : value + " " + label;
    }

    /**
     * Symbol/code label for the apartment currency: the property
     * country's currency when the country is known, else the API
     * currency code, then the raw currency text. Empty when
     * neither currency nor country is usable.
     */
    public static String currencyLabel(String currency, String country) {
        Currency resolved = currencyForCountry(country);
        if (resolved == null) {
            resolved = currencyForCode(currency);
        }
        if (resolved != null) {
            // Locale.US keeps the label stable on every device:
            // EUR -> €, BRL -> R$, PLN -> PLN.
            String symbol = resolved.getSymbol(Locale.US);
            return symbol != null && !symbol.trim().isEmpty()
                    ? symbol.trim() : resolved.getCurrencyCode();
        }
        return currency != null ? currency.trim() : "";
    }

    private static boolean isValidCurrencyCode(String currency) {
        return currencyForCode(currency) != null;
    }

    private static Currency currencyForCode(String currency) {
        if (currency == null || currency.trim().isEmpty()) {
            return null;
        }
        try {
            return Currency.getInstance(currency.trim().toUpperCase(Locale.US));
        } catch (IllegalArgumentException invalidCode) {
            return null;
        }
    }

    private static Currency currencyForCountry(String country) {
        String code = countryCode(country);
        if (code == null) {
            return null;
        }
        try {
            return Currency.getInstance(new Locale("", code));
        } catch (IllegalArgumentException noCurrencyForCountry) {
            return null;
        }
    }

    // "IE"/"ie" as sent, or a full country name if the backend
    // sends that instead of the code. CRM country names are not
    // necessarily English ("Irlandia", "Brasil"), so match the
    // display name in the app's languages, not only English.
    private static final Locale[] COUNTRY_NAME_LOCALES = {
            Locale.US, new Locale("pl"), new Locale("pt"),
            new Locale("es"), new Locale("de"), new Locale("fr")
    };

    private static String countryCode(String country) {
        if (country == null || country.trim().isEmpty()) {
            return null;
        }
        String text = country.trim();
        if (text.length() == 2) {
            return text.toUpperCase(Locale.US);
        }
        for (String isoCountry : Locale.getISOCountries()) {
            for (Locale locale : COUNTRY_NAME_LOCALES) {
                if (new Locale("", isoCountry)
                        .getDisplayCountry(locale).equalsIgnoreCase(text)) {
                    return isoCountry;
                }
            }
        }
        return null;
    }

    /**
     * Apartment balance for the Balance tile: balanceAmount with the
     * API currency/country, else the preformatted balance string
     * reformatted into that same currency.
     */
    public static String formattedBalance(Finances finances) {
        if (finances == null) {
            return "-";
        }
        if (finances.balanceAmount != null) {
            return formatAmount(finances.balanceAmount,
                    finances.currency, finances.effectiveCountry());
        }
        if (finances.balance != null && !finances.balance.trim().isEmpty()) {
            return formatPreformattedAmount(finances.balance,
                    finances.currency, finances.effectiveCountry());
        }
        return "-";
    }

    /**
     * Preformatted server amount ("500.00 XXX" in lastRent/balance)
     * shown in the apartment currency instead of whatever currency
     * text the string carries. Unparseable values, and values with
     * no apartment currency/country to reformat into, stay as sent;
     * missing values show "-".
     */
    public static String formatPreformattedAmount(String rawAmount,
                                                  String currency, String country) {
        if (rawAmount == null || rawAmount.trim().isEmpty()) {
            return "-";
        }
        String text = rawAmount.trim();
        String label = currencyLabel(currency, country);
        if (label.isEmpty()) {
            return text;
        }
        Matcher matcher = PREFORMATTED_AMOUNT.matcher(text);
        if (!matcher.matches()) {
            return text;
        }
        try {
            double amount = Double.parseDouble(
                    matcher.group(1).replace(',', '.'));
            return formatAmount(amount, currency, country);
        } catch (NumberFormatException unparseable) {
            return text;
        }
    }

    /**
     * Left cell of a generated Advance Pay row under the Balance
     * tile: payment date, then issued date and status when the API
     * sends them. Labels come from string resources in the caller.
     */
    public static String formatAdvanceRowText(Finances.AdvancePayment advancePayment,
                                              String issuedLabel, String statusLabel) {
        if (advancePayment == null) {
            return "-";
        }
        StringBuilder text = new StringBuilder(
                formatDate(advancePayment.paymentDate));
        if (advancePayment.issuedDate != null
                && !advancePayment.issuedDate.trim().isEmpty()) {
            text.append('\n');
            if (issuedLabel != null && !issuedLabel.trim().isEmpty()) {
                text.append(issuedLabel.trim()).append(": ");
            }
            text.append(formatDate(advancePayment.issuedDate));
        }
        if (advancePayment.status != null
                && !advancePayment.status.trim().isEmpty()) {
            text.append('\n');
            if (statusLabel != null && !statusLabel.trim().isEmpty()) {
                text.append(statusLabel.trim()).append(": ");
            }
            text.append(advancePayment.status.trim());
        }
        return text.toString();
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
        Date date = parseDate(rawDate);
        return date != null
                ? new SimpleDateFormat(DISPLAY_FORMAT, Locale.US).format(date)
                : rawDate.trim();
    }

    /**
     * Server date string as a Date, or null when missing or in no
     * known format. Used by the monthly Finances chart to bucket
     * advance payments/payments by calendar month.
     */
    public static Date parseDate(String rawDate) {
        if (rawDate == null || rawDate.trim().isEmpty()) {
            return null;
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
                    return date;
                }
            } catch (ParseException ignored) {
                // try the next known server format
            }
        }
        return null;
    }
}

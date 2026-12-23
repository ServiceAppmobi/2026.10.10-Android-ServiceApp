package pl.mobilemanagement.izarzadca.common.notification;

import java.util.regex.Pattern;

/** Removes the product name from user-visible notification titles and bodies. */
public final class NotificationTextSanitizer {
    private static final Pattern BRAND = Pattern.compile("(?i)\\bServiceApp\\b");
    private static final Pattern EDGE_PUNCTUATION = Pattern.compile("^[\\s•·—–:|\\-]+|[\\s•·—–:|\\-]+$");

    private NotificationTextSanitizer() {}

    public static String withoutBrand(String value) {
        if (value == null || value.isEmpty()) return "";
        String cleaned = BRAND.matcher(value).replaceAll("");
        return EDGE_PUNCTUATION.matcher(cleaned).replaceAll("").trim();
    }
}

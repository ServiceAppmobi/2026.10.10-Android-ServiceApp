package pl.mobilemanagement.izarzadca.tabs.profile.community.model;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks the most plausible digital meter reading (water / electricity / gas)
 * out of raw ML Kit OCR text. Pure Java so it is unit-testable without a
 * camera: the scanner feeds it the recognised text of each preview frame
 * plus the previous reading / typical monthly usage of the selected meter,
 * and only a candidate that repeats across frames is offered to the user,
 * who still confirms or edits it in the reading form before saving.
 */
public final class MeterOcr {

    // Spaced-out display digits ("1 2 4 8"), thousands groups ("1.248",
    // "1 248") and plain / decimal readings ("001248", "1248.5", "312,4").
    private static final Pattern TOKEN = Pattern.compile(
            "\\d(?: \\d){3,9}"
                    + "|\\d{1,3}(?:[ .]\\d{3})+(?:[.,]\\d{1,2})?"
                    + "|\\d+(?:[.,]\\d{1,3})?");

    private MeterOcr() {
    }

    /**
     * @param text     raw OCR text of one frame (may contain serial numbers,
     *                 dates, units and other labels around the display)
     * @param previous latest known reading of this meter, or 0 if none
     * @param average  typical monthly usage of this meter kind
     * @return plain reading ("1260", "1260.5") or null when nothing in the
     *         text looks like a meter reading
     */
    public static String bestCandidate(String text, double previous, double average) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String normalized = text.replaceAll("(?<=\\d)[Oo](?=\\d)", "0");
        String best = null;
        double bestScore = 0;
        for (String line : normalized.split("\\n")) {
            String lower = line.toLowerCase(Locale.ROOT);
            Matcher matcher = TOKEN.matcher(line);
            while (matcher.find()) {
                String raw = matcher.group();
                int digits = 0;
                for (int i = 0; i < raw.length(); i++) {
                    if (Character.isDigit(raw.charAt(i))) {
                        digits++;
                    }
                }
                // A meter display shows 3-9 digits; longer runs are serial
                // numbers, shorter ones are fragments of dates or labels.
                if (digits < 3 || digits > 9) {
                    continue;
                }
                Double value = parse(raw);
                if (value == null || value <= 0) {
                    continue;
                }
                double score = score(raw, digits, value, lower, previous, average);
                if (score > bestScore) {
                    bestScore = score;
                    best = plain(value);
                }
            }
        }
        return best;
    }

    private static double score(String raw, int digits, double value, String line,
                                double previous, double average) {
        double score;
        if (digits >= 4 && digits <= 8) {
            score = 40;
        } else if (digits == 3) {
            score = 25;
        } else {
            score = 15;
        }
        boolean decimal = value != Math.floor(value);
        if (decimal) {
            score += 5;
            // "02.12" style fragments are dates, not readings: a real
            // decimal reading has at least three integer digits.
            if (value < 100) {
                score -= 50;
            }
        }
        // A bare year is a date / production year, not a reading.
        if (!decimal && value >= 2020 && value <= 2035 && digits == 4) {
            score -= 50;
        }
        if (line.contains("kwh") || line.contains("m3") || line.contains("m³")) {
            score += 15;
        }
        if (line.contains("serial") || line.contains("no.") || line.contains("nr")
                || line.contains("id:")) {
            score -= 40;
        }
        if (previous > 0) {
            double diff = value - previous;
            if (diff < 0) {
                // Readings only grow; a smaller number is another label
                // (or a misread digit the user would have to correct).
                score -= 60;
            } else if (average > 0 && diff <= Math.max(average * 3, average + 10)) {
                score += 40 - 10 * diff / Math.max(average * 3, average + 10);
            } else if (average > 0 && diff <= average * 10) {
                score += 10;
            } else {
                score -= 20;
            }
        } else {
            score += 10;
        }
        return score;
    }

    /** Parses one token, treating a 3-digit group after a separator as thousands. */
    private static Double parse(String raw) {
        String token = raw.replace(" ", "");
        int dot = token.lastIndexOf('.');
        int comma = token.lastIndexOf(',');
        int separator = Math.max(dot, comma);
        try {
            if (separator < 0) {
                return Double.parseDouble(token);
            }
            String integerPart = token.substring(0, separator)
                    .replace(".", "").replace(",", "");
            String fractionPart = token.substring(separator + 1);
            if (fractionPart.length() == 3) {
                // "1.248" / "1,248" is a thousands group, not a decimal.
                return Double.parseDouble(integerPart + fractionPart);
            }
            return Double.parseDouble(integerPart + "." + fractionPart);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Plain digits without grouping or leading zeros ("1260", "1260.5"). */
    static String plain(double value) {
        if (value == Math.floor(value)) {
            return String.valueOf((long) value);
        }
        String text = String.format(Locale.US, "%.3f", value);
        while (text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
    }
}

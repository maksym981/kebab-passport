package net.kebabrepublic.passport.util;

import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formats sequential passport numbers such as {@code ПС-000001}. */
public final class PassportNumbers {

    private static volatile String prefix = "ПС-";
    private static volatile int digits = 6;

    private PassportNumbers() {
    }

    public static void configure(String newPrefix, int newDigits) {
        prefix = newPrefix;
        digits = Math.max(1, newDigits);
    }

    public static String format(long number) {
        return prefix + String.format("%0" + digits + "d", number);
    }

    /** Accepts {@code ПС-000042}, {@code 000042} or {@code 42}. Latin "PS-" is accepted as well. */
    public static OptionalLong parse(String text) {
        if (text == null) {
            return OptionalLong.empty();
        }
        String t = text.trim();
        if (t.regionMatches(true, 0, prefix, 0, prefix.length())) {
            t = t.substring(prefix.length());
        } else if (t.regionMatches(true, 0, "PS-", 0, 3)) {
            t = t.substring(3);
        }
        Matcher m = Pattern.compile("\\d{1,12}").matcher(t);
        if (!m.matches()) {
            return OptionalLong.empty();
        }
        long n = Long.parseLong(t);
        return n > 0 ? OptionalLong.of(n) : OptionalLong.empty();
    }

    public static boolean looksLikeNumber(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim();
        return t.regionMatches(true, 0, prefix, 0, prefix.length())
                || t.regionMatches(true, 0, "PS-", 0, 3)
                || t.matches("\\d{1,12}");
    }
}

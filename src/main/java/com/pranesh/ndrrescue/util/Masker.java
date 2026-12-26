package com.pranesh.ndrrescue.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes personal data before text leaves our process (LLM prompts) or reaches logs.
 * Legal asked that phone numbers and addresses never reach a third-party AI.
 */
public final class Masker {

    private static final Pattern PHONE =
            Pattern.compile("(?<!\\d)(?:\\+?91[\\s-]?)?[6-9]\\d{9}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    private static final Pattern DIGIT = Pattern.compile("\\d");

    private Masker() {
    }

    /** "9167021521" becomes "******1521". */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 4) {
            return "****";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < phone.length() - 4; i++) {
            out.append('*');
        }
        return out.append(phone.substring(phone.length() - 4)).toString();
    }

    /** Text safe to send to the LLM: no phones, emails, customer name or any digits. */
    public static String forLlm(String text, String customerName) {
        if (text == null) {
            return "";
        }
        String out = PHONE.matcher(text).replaceAll("[PHONE]");
        out = EMAIL.matcher(out).replaceAll("[EMAIL]");
        if (customerName != null) {
            for (String part : customerName.trim().split("\\s+")) {
                if (part.length() >= 3) {
                    out = out.replaceAll("(?i)" + Pattern.quote(part), "[NAME]");
                }
            }
        }
        // House numbers and pincodes are digits, so all digits go.
        return DIGIT.matcher(out).replaceAll("#");
    }

    /** Text safe for application logs: masked like LLM text and cut to 120 characters. */
    public static String forLog(String text, String customerName) {
        String masked = forLlm(text, customerName);
        return masked.length() > 120 ? masked.substring(0, 120) + "..." : masked;
    }

    /** Replaces just phone numbers, keeping everything else (used on TMS error bodies). */
    public static String phonesOnly(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = PHONE.matcher(text);
        return m.replaceAll("[PHONE]");
    }
}

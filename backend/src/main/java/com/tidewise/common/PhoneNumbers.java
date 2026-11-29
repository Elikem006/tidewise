package com.tidewise.common;

/**
 * Ghana phone numbers arrive in many shapes: 0244123456, 244123456,
 * 233244123456, +233 24 412 3456. Everything is stored as E.164 (+233XXXXXXXXX).
 */
public final class PhoneNumbers {

    private PhoneNumbers() {}

    public static String normalize(String raw) {
        if (raw == null) throw ApiException.badRequest("Phone number is required");
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.startsWith("00233")) digits = digits.substring(2);
        if (digits.startsWith("233") && digits.length() == 12) return "+" + digits;
        if (digits.startsWith("0") && digits.length() == 10) return "+233" + digits.substring(1);
        if (digits.length() == 9) return "+233" + digits;
        throw ApiException.badRequest("'" + raw + "' is not a valid Ghana phone number");
    }

    /** Same as normalize but returns null instead of throwing. */
    public static String tryNormalize(String raw) {
        try {
            return normalize(raw);
        } catch (ApiException e) {
            return null;
        }
    }

    /** MTN MoMo wants the MSISDN without the plus sign: 233244123456. */
    public static String toMsisdn(String e164) {
        return e164.startsWith("+") ? e164.substring(1) : e164;
    }

    /** 0244123456 — how traders and collectors write numbers. */
    public static String toLocal(String e164) {
        return e164.startsWith("+233") ? "0" + e164.substring(4) : e164;
    }

    /** 024****456 — for lender-facing views and logs. */
    public static String mask(String e164) {
        String local = toLocal(e164);
        if (local.length() < 7) return "***";
        return local.substring(0, 3) + "****" + local.substring(local.length() - 3);
    }
}

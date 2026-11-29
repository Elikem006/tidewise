package com.tidewise.common;

import java.security.SecureRandom;

/** Short human-friendly codes: receipts (read off an SMS) and lender share codes (typed on a keypad). */
public final class Codes {

    private Codes() {}

    private static final SecureRandom RNG = new SecureRandom();
    // No 0/O, 1/I/L — receipt codes get read aloud and copied by hand.
    private static final char[] RECEIPT_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();

    /** e.g. "TW7K3P9" — 31^5 ≈ 28.6M combinations; uniqueness is enforced by the DB. */
    public static String receipt() {
        StringBuilder sb = new StringBuilder("TW");
        for (int i = 0; i < 5; i++) sb.append(RECEIPT_ALPHABET[RNG.nextInt(RECEIPT_ALPHABET.length)]);
        return sb.toString();
    }

    /** 6 digits, so a trader can relay it from a basic phone. Guarded by expiry + rate limiting. */
    public static String shareCode() {
        return String.format("%06d", RNG.nextInt(1_000_000));
    }

    /** Normalises what a person typed: "tw 7k3-p9" -> "TW7K3P9". */
    public static String cleanReceipt(String typed) {
        if (typed == null) return "";
        String s = typed.toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (!s.startsWith("TW") && s.length() == 5) s = "TW" + s;
        return s;
    }
}

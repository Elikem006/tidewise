package com.tidewise.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Money {

    private Money() {}

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    public static BigDecimal of(BigDecimal v) {
        return v == null ? ZERO : v.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal of(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    /** "GHS 20.00" */
    public static String ghs(BigDecimal v) {
        return "GHS " + of(v).toPlainString();
    }

    /** "GHS20" or "GHS20.50" — compact form for SMS and USSD where every character counts. */
    public static String ghsShort(BigDecimal v) {
        BigDecimal x = of(v);
        String s = x.stripTrailingZeros().scale() <= 0 ? x.setScale(0, RoundingMode.UNNECESSARY).toPlainString() : x.toPlainString();
        return "GHS" + s;
    }

    /**
     * How an amount is spoken on the voice line: "50 cedis", "1 cedi", "12 cedis 50 pesewas", "50 pesewas".
     * Numbers stay as digits so both the browser's speech and recorded number clips can read them.
     */
    public static String spoken(BigDecimal v) {
        BigDecimal x = of(v).abs();
        long cedis = x.longValue();
        int pesewas = x.subtract(BigDecimal.valueOf(cedis)).movePointRight(2).intValue();
        String c = cedis + (cedis == 1 ? " cedi" : " cedis");
        if (pesewas == 0) return c;
        String p = pesewas + (pesewas == 1 ? " pesewa" : " pesewas");
        return cedis == 0 ? p : c + " " + p;
    }
}

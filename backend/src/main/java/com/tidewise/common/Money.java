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
}

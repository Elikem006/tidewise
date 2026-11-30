package com.tidewise.wallet;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Which cedi notes make up a cash-out, so a blind customer can't be short-changed: her call says "two 50-cedi
 * notes and one 20-cedi note" and the agent screen shows the same list. Worked out in one place, so the two can
 * never disagree. Fewest pieces first (largest note first); the list of notes is a setting.
 */
@Component
public class CashNotes {

    /** {@code count} pieces of {@code note} cedis. */
    public record NoteCount(int note, int count) {}

    private static final String[] WORDS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"};

    private final List<Integer> notes;
    private final Set<Integer> coins;

    @org.springframework.beans.factory.annotation.Autowired
    public CashNotes(WalletProperties props) {
        this(props.cashNotes(), props.cashCoins());
    }

    CashNotes(List<Integer> notes, List<Integer> coins) {
        this.notes = notes.stream().distinct().sorted(Comparator.reverseOrder()).toList();
        this.coins = Set.copyOf(coins);
        if (this.notes.isEmpty() || this.notes.get(this.notes.size() - 1) != 1) {
            throw new IllegalArgumentException("tidewise.wallet.cash-notes must include 1, so every whole amount splits");
        }
    }

    /** 70 → [50 × 1, 20 × 1]. Whole cedis only (cash-outs are whole cedis). */
    public List<NoteCount> breakdown(BigDecimal amount) {
        BigDecimal whole = amount.stripTrailingZeros();
        if (whole.signum() <= 0 || whole.scale() > 0) throw new IllegalArgumentException("Cash comes in whole cedis");
        long left = whole.longValueExact();
        List<NoteCount> out = new ArrayList<>();
        for (int n : notes) {
            long c = left / n;
            if (c > 0) {
                out.add(new NoteCount(n, (int) c));
                left -= c * n;
            }
        }
        return List.copyOf(out);
    }

    /** "two 50-cedi notes and one 20-cedi note". Counts in words, values in digits, so she never hears "2 50". */
    public String spoken(List<NoteCount> breakdown) {
        List<String> parts = new ArrayList<>();
        for (NoteCount nc : breakdown) {
            String count = nc.count() < WORDS.length ? WORDS[nc.count()] : String.valueOf(nc.count());
            String kind = coins.contains(nc.note()) ? "coin" : "note";
            parts.add(count + " " + nc.note() + "-cedi " + kind + (nc.count() == 1 ? "" : "s"));
        }
        if (parts.size() == 1) return parts.get(0);
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    /** "1x50 1x20", short enough for the SMS receipt. */
    public static String sms(List<NoteCount> breakdown) {
        return String.join(" ", breakdown.stream().map(nc -> nc.count() + "x" + nc.note()).toList());
    }
}

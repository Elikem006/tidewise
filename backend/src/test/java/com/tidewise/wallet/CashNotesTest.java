package com.tidewise.wallet;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The note breakdown she hears and the agent sees: fewest pieces, adds up exactly, spoken clearly. */
class CashNotesTest {

    final CashNotes notes = new CashNotes(List.of(1, 2, 5, 10, 20, 50, 100, 200), List.of(1));   // any order in

    static CashNotes.NoteCount n(int note, int count) { return new CashNotes.NoteCount(note, count); }

    @Test
    void fewestPiecesLargestFirst() {
        assertThat(notes.breakdown(new BigDecimal("50"))).containsExactly(n(50, 1));
        assertThat(notes.breakdown(new BigDecimal("70"))).containsExactly(n(50, 1), n(20, 1));
        assertThat(notes.breakdown(new BigDecimal("280"))).containsExactly(n(200, 1), n(50, 1), n(20, 1), n(10, 1));
        assertThat(notes.breakdown(new BigDecimal("999"))).containsExactly(n(200, 4), n(100, 1), n(50, 1), n(20, 2), n(5, 1), n(2, 2));
        assertThat(notes.breakdown(new BigDecimal("1000"))).containsExactly(n(200, 5));
        assertThat(notes.breakdown(new BigDecimal("1"))).containsExactly(n(1, 1));
        assertThat(notes.breakdown(new BigDecimal("2.00"))).containsExactly(n(2, 1));
    }

    @Test
    void everyAmountFrom1To1000AddsUpExactly() {
        for (int a = 1; a <= 1000; a++) {
            int sum = notes.breakdown(BigDecimal.valueOf(a)).stream().mapToInt(x -> x.note() * x.count()).sum();
            assertThat(sum).as("amount " + a).isEqualTo(a);
        }
    }

    @Test
    void spokenWithCountsInWordsAndCoinsCalledCoins() {
        assertThat(notes.spoken(notes.breakdown(new BigDecimal("50")))).isEqualTo("one 50-cedi note");
        assertThat(notes.spoken(notes.breakdown(new BigDecimal("120")))).isEqualTo("one 100-cedi note and one 20-cedi note");
        assertThat(notes.spoken(notes.breakdown(new BigDecimal("280"))))
                .isEqualTo("one 200-cedi note, one 50-cedi note, one 20-cedi note and one 10-cedi note");
        assertThat(notes.spoken(notes.breakdown(new BigDecimal("1000")))).isEqualTo("five 200-cedi notes");
        assertThat(notes.spoken(notes.breakdown(new BigDecimal("3")))).isEqualTo("one 2-cedi note and one 1-cedi coin");
        assertThat(notes.spoken(List.of(n(1, 2)))).isEqualTo("two 1-cedi coins");
        assertThat(notes.spoken(List.of(n(200, 12)))).isEqualTo("12 200-cedi notes");
    }

    @Test
    void smsFormIsShort() {
        assertThat(CashNotes.sms(notes.breakdown(new BigDecimal("999")))).isEqualTo("4x200 1x100 1x50 2x20 1x5 2x2");
    }

    @Test
    void cashIsWholeCedisAndTheNotesMustInclude1() {
        assertThatThrownBy(() -> notes.breakdown(new BigDecimal("12.50"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> notes.breakdown(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CashNotes(List.of(50, 20), List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}

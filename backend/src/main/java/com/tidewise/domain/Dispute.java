package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A trader's report that something is wrong with one payment ("Report a problem" on USSD, option 6).
 * While it is OPEN, that payment is left out of her TideWise score, and lenders see the count.
 * The collector resolves it in the app with a note.
 */
@Entity
@Table(name = "disputes", indexes = {
        @Index(name = "idx_disputes_trader", columnList = "trader_id,status"),
        @Index(name = "idx_disputes_collector", columnList = "collector_id,status")
})
@Getter
@Setter
public class Dispute {

    public enum Reason {
        NOT_PAID("Not paid"), WRONG_AMOUNT("Wrong amount"), OTHER("Other");

        private final String label;

        Reason(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum Status { OPEN, RESOLVED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The payment she is reporting (found by its receipt code). */
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "contribution_id")
    private Contribution payment;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "trader_id")
    private Trader trader;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "collector_id")
    private Collector collector;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Reason reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.OPEN;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant resolvedAt;

    @Column(length = 300)
    private String resolutionNote;
}

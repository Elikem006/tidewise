package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One daily susu payment. Modelled on Tally's Expense (amount, method, status, MoMo reference). */
@Entity
@Table(name = "contributions", indexes = {
        @Index(name = "idx_contrib_trader_date", columnList = "trader_id,contribution_date"),
        @Index(name = "idx_contrib_collector_date", columnList = "collector_id,contribution_date"),
        @Index(name = "idx_contrib_cycle", columnList = "cycle_id")
})
@Getter
@Setter
public class Contribution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "trader_id")
    private Trader trader;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "collector_id")
    private Collector collector;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "cycle_id")
    private SavingsCycle cycle;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TxStatus status;

    /** Market day this payment counts for. */
    @Column(name = "contribution_date", nullable = false)
    private LocalDate contributionDate;

    /** When the collector recorded it. */
    @Column(nullable = false)
    private Instant recordedAt;

    /** Printed on the SMS; the trader can check it on USSD (option 3). */
    @Column(nullable = false, unique = true, length = 12)
    private String receiptCode;

    @Column(unique = true)
    private String momoReferenceId;

    private String failureReason;
}

package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One susu cycle (about a month). Contributions accumulate; at the end the trader is paid out minus the fee. */
@Entity
@Table(name = "savings_cycles", indexes = @Index(name = "idx_cycles_trader", columnList = "trader_id"))
@Getter
@Setter
public class SavingsCycle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "trader_id")
    private Trader trader;

    @Column(nullable = false)
    private LocalDate startDate;

    /** Inclusive last day of the cycle. */
    @Column(nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CycleStatus status = CycleStatus.OPEN;

    // Filled in at payout:
    @Column(precision = 12, scale = 2)
    private BigDecimal totalSaved;
    @Column(precision = 12, scale = 2)
    private BigDecimal fee;
    @Column(precision = 12, scale = 2)
    private BigDecimal payoutAmount;
    private Instant closedAt;

    @Version
    private Long version;
}

package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** A susu collector. The only person who logs into the TideWise app. */
@Entity
@Table(name = "collectors")
@Getter
@Setter
public class Collector {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** E.164, unique — used to log in. */
    @Column(nullable = false, unique = true)
    private String phone;

    @Column(nullable = false)
    private String passwordHash;

    /** e.g. "Tamale Central Market" */
    private String market;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FeePolicy feePolicy = FeePolicy.ONE_DAY_PER_CYCLE;

    /** Only used when feePolicy = PERCENT, e.g. 3.33 */
    @Column(precision = 5, scale = 2)
    private BigDecimal feePercent;

    /** Length of a savings cycle in days. Susu cycles are traditionally ~a month. */
    @Column(nullable = false)
    private int cycleLengthDays = 31;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}

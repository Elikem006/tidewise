package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A market trader who saves with a collector. She does not need a smartphone:
 * she gets SMS receipts and uses the USSD menu.
 */
@Entity
@Table(name = "traders", indexes = @Index(name = "idx_traders_collector", columnList = "collector_id"))
@Getter
@Setter
public class Trader {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** E.164, unique — the USSD session identifies her by this number. */
    @Column(nullable = false, unique = true)
    private String phone;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "collector_id")
    private Collector collector;

    /** e.g. "Tamale Central Market" */
    private String market;

    /** What she sells, e.g. "Yam", "Maize", "Shea butter" */
    private String goods;

    /** Agreed daily contribution. The ONE_DAY_PER_CYCLE fee equals this amount. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal dailyAmount;

    /** BCrypt hash of her 4-digit USSD PIN. Null until she sets it via USSD — the collector never sees it. */
    private String pinHash;

    @Column(nullable = false)
    private LocalDate joinedOn;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    /**
     * Language for her SMS. Nullable column so existing databases upgrade cleanly (ddl-auto=update);
     * a missing value always means English.
     */
    @Enumerated(EnumType.STRING)
    @Column(length = 8)
    private Language language = Language.EN;

    /** Day she last got the missed-day reminder SMS, so it is sent at most once a day. */
    private LocalDate lastNudgedOn;

    public Language getLanguage() {
        return language == null ? Language.EN : language;
    }
}

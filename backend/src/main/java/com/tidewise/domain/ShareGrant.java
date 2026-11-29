package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * The trader's consent to show her savings record to a lender. She creates it on USSD
 * (with her PIN), gives the code to the bank, and can revoke it any time.
 */
@Entity
@Table(name = "share_grants", indexes = @Index(name = "idx_share_code", columnList = "code"))
@Getter
@Setter
public class ShareGrant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "trader_id")
    private Trader trader;

    @Column(nullable = false, length = 6)
    private String code;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant revokedAt;

    @Column(nullable = false)
    private int viewCount = 0;

    public boolean isActive(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }
}

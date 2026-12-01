package com.tidewise.agent;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * An agent asking to pay out cash from her wallet. Nothing moves until SHE approves on HER phone:
 * she hears the agent's name, place and amount, presses 1, and types her PIN. The agent only ever sees the status.
 */
@Entity
@Table(name = "cashout_requests", indexes = @Index(name = "idx_cashout_customer", columnList = "customer_phone, status"))
@Getter
@Setter
public class CashoutRequest {

    public enum Status {
        WAITING_APPROVAL,
        APPROVED,
        /** She pressed 2, declined the ring, hung up, or stayed silent at the read-back. */
        REFUSED,
        /** Nobody approved within 2 minutes. */
        EXPIRED,
        /** Too many wrong PINs. */
        PIN_LOCKED,
        /**
         * Not enough money or over her daily limit. One status for both, on purpose: the agent must not learn
         * anything about her balance. She hears the real reason on her own phone.
         */
        DECLINED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long agentId;

    /** E.164 */
    @Column(name = "customer_phone", nullable = false)
    private String customerPhone;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.WAITING_APPROVAL;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant decidedAt;

    /** Wallet receipt code once approved. */
    private String receipt;
}

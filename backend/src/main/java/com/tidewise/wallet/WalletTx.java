package com.tidewise.wallet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One line in a wallet's ledger. Rows are only ever added, never changed: a send writes a SEND_OUT on the
 * sender's wallet and a SEND_IN on the receiver's, a cash-out writes one CASHOUT.
 */
@Entity
@Table(name = "wallet_txs", indexes = {
        @Index(name = "idx_wallet_txs_wallet", columnList = "wallet_id, created_at")
})
@Getter
@Setter
public class WalletTx {

    public enum Type {
        /** Sample opening balance (prototype only). */
        DEPOSIT,
        SEND_OUT,
        SEND_IN,
        CASHOUT,
        /** A large send in its cooling-off wait: already off her balance, not yet with the receiver. */
        SEND_HELD,
        /** A held send she cancelled: the money back on her balance. */
        SEND_REFUND
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "wallet_id")
    private Wallet wallet;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Type type;

    /** Always positive; the type says which way it went. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balanceAfter;

    /** Who was on the other side, as she would hear it: "Rabi" or "Kofi at Aboabo Market". */
    private String counterpartyName;
    private String counterpartyPhone;
    private Long agentId;
    /** The {@link PendingTransfer} for SEND_HELD, SEND_REFUND and a released SEND_IN. */
    private Long transferId;

    /** SEND_IN: the sender's full name, as her voice alert says it ("Zuweira Abdulai sent you 30 cedis"). */
    private String counterpartyFullName;

    /**
     * SEND_IN: false until her voice alert has been spoken (on the alert call, or at the start of her next call).
     * Null on older rows means already heard.
     */
    private Boolean announced;

    /** Short code read off the SMS receipt, e.g. TW7K3P9. Both sides of a send share one code. */
    @Column(nullable = false, length = 12)
    private String receipt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}

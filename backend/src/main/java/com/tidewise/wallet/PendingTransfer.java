package com.tidewise.wallet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A large send in its cooling-off wait (FIN-B: amounts over a threshold wait a short time, during which she can
 * cancel). The money has already left her balance, so it can't be spent twice; the receiver gets nothing until
 * {@link #releaseAt}. Saved in the database so a restart doesn't lose or double-pay it.
 */
@Entity
@Table(name = "pending_transfers", indexes = {
        @Index(name = "idx_pending_from", columnList = "from_phone, status"),
        @Index(name = "idx_pending_due", columnList = "status, release_at")
})
@Getter
@Setter
public class PendingTransfer {

    public enum Status { HELD, RELEASED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** E.164 */
    @Column(name = "from_phone", nullable = false)
    private String fromPhone;

    /** E.164 */
    @Column(nullable = false)
    private String toPhone;

    /** Receiver's full name, as read back to her: "Rabi Abdulai". */
    @Column(nullable = false)
    private String toName;

    /** Short labels for receipts and history: "Rabi at Kalpohin, Tamale". */
    @Column(nullable = false)
    private String toLabel;

    @Column(nullable = false)
    private String fromLabel;

    /** Sender's full name, for the receiver's voice alert. Null on older rows (the label is used instead). */
    private String fromName;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.HELD;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(name = "release_at", nullable = false)
    private Instant releaseAt;

    private Instant decidedAt;

    /** One receipt code for the whole send: hold, release or cancel. */
    @Column(nullable = false, length = 12)
    private String receipt;
}

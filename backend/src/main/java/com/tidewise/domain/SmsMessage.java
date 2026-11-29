package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Every SMS we send is stored — the demo outbox reads from here when no SMS provider is configured. */
@Entity
@Table(name = "sms_messages", indexes = @Index(name = "idx_sms_to", columnList = "recipient"))
@Getter
@Setter
public class SmsMessage {

    public enum Status { QUEUED, SENT, SIMULATED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recipient", nullable = false)
    private String to;

    @Column(nullable = false, length = 640)
    private String body;

    /** RECEIPT, PAYOUT, WELCOME, SHARE_CODE, SHARE_VIEWED, ... */
    @Column(nullable = false)
    private String kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.QUEUED;

    private String providerMessageId;
    private String providerError;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}

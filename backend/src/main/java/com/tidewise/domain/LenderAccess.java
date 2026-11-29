package com.tidewise.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Audit trail: who looked at a trader's record, and when. The trader is told by SMS each time. */
@Entity
@Table(name = "lender_access_log")
@Getter
@Setter
public class LenderAccess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "grant_id")
    private ShareGrant grant;

    @Column(nullable = false)
    private String lenderName;

    private String ipAddress;

    @Column(nullable = false)
    private Instant viewedAt = Instant.now();
}

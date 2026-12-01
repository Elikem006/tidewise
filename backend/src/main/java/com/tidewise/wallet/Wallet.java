package com.tidewise.wallet;

import com.tidewise.domain.Language;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * PROTOTYPE: a simulated mobile money wallet for a TideWise Voice user. In production the balance lives with a
 * licensed mobile money provider; here it is sample data so the demo runs offline.
 *
 * The PIN hash never leaves this entity: no view, log line or API response includes it. There is deliberately
 * no Lombok {@code @ToString}/{@code @Data} here so it can't leak through a log statement either.
 */
@Entity
@Table(name = "wallets")
@Getter
@Setter
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Full name, e.g. "Zuweira Abdulai". Prompts use the first name only. */
    @Column(nullable = false)
    private String name;

    /** E.164 and unique: the voice line identifies her by the number she calls from. */
    @Column(nullable = false, unique = true)
    private String phone;

    /** Where she lives or trades, e.g. "Aboabo, Tamale". Read back to a sender as "{first name} at {place}". */
    private String place;

    /** BCrypt hash of her 4-digit wallet PIN. */
    private String pinHash;

    @Enumerated(EnumType.STRING)
    @Column(length = 8)
    private Language language = Language.EN;

    /** False until she picks English or Dagbani on her first call. Null (older rows) means not yet. */
    private Boolean languageChosen = false;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    /** Most she can send plus cash out per day (Accra time). Null means the default from tidewise.wallet. */
    @Column(precision = 12, scale = 2)
    private BigDecimal dailyLimit;

    /** Optional family member or helper who gets an SMS for large amounts. They never see or hear the PIN. */
    private String trustedContactPhone;
    private String trustedContactName;

    /** Amount at or above which the trusted contact is alerted. Null means the default from tidewise.wallet. */
    @Column(precision = 12, scale = 2)
    private BigDecimal alertThreshold;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    /** How many times the data-sharing question was put to her without an answer (at most 2). Null means 0. */
    private Integer dataOffers = 0;

    public Language getLanguage() {
        return language == null ? Language.EN : language;
    }

    public boolean isLanguageChosen() {
        return Boolean.TRUE.equals(languageChosen);
    }

    public int getDataOffers() {
        return dataOffers == null ? 0 : dataOffers;
    }
}

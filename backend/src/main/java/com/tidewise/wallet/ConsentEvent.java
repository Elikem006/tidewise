package com.tidewise.wallet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One data-sharing choice she made on a call (docs/VOICE.md, "Data sharing"). Append-only: never updated or deleted
 * in normal use, and the latest event for her number is her current choice.
 *
 * PROTOTYPE: only the choice is stored. Nothing is recorded and no key presses are kept, whatever she chose.
 * Kept by phone number, not a foreign key, so the record of a choice outlives demo resets of the wallets table.
 */
@Entity
@Table(name = "consent_events", indexes = @Index(columnList = "phone"))
@Getter
@NoArgsConstructor
public class ConsentEvent {

    /** NONE: nothing is shared. USAGE: key presses and timings, no audio. VOICE: usage plus, later, practice recordings. */
    public enum Level { NONE, USAGE, VOICE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** E.164 */
    @Column(nullable = false, length = 20)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Level level;

    /** Which wording she heard, so a later change of the prompts never stretches an old yes. */
    @Column(nullable = false, length = 16)
    private String scriptVersion;

    /** The language she heard it in: en, dag. */
    @Column(nullable = false, length = 8)
    private String lang;

    /** Where she chose: "voice" (the phone call). */
    @Column(nullable = false, length = 8)
    private String channel;

    @Column(nullable = false)
    private Instant createdAt;

    public ConsentEvent(String phone, Level level, String scriptVersion, String lang, String channel, Instant at) {
        this.phone = phone;
        this.level = level;
        this.scriptVersion = scriptVersion;
        this.lang = lang;
        this.channel = channel;
        this.createdAt = at;
    }
}

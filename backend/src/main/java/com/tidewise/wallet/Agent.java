package com.tidewise.wallet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** PROTOTYPE: a sample mobile money agent who pays out cash. She approves every cash-out on her own phone. */
@Entity
@Table(name = "wallet_agents")
@Getter
@Setter
public class Agent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Full name; prompts use the first name ("Kofi at Aboabo Market"). */
    @Column(nullable = false)
    private String name;

    /** e.g. "Aboabo Market" */
    @Column(nullable = false)
    private String place;

    @Column(nullable = false, unique = true)
    private String phone;
}

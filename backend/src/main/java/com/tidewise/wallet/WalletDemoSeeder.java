package com.tidewise.wallet;

import com.tidewise.common.Codes;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.Language;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * SAMPLE DATA ONLY, for the TideWise Voice prototype. Made-up people and numbers; no real person.
 *
 * Wallets (PIN for all: tidewise.wallet.demo-pin, 1234 by default):
 *   0245100001  Zuweira Abdulai  (blind; the hero)       Aboabo, Tamale   GHS 280  English   trusted contact: Rabi
 *   0245100002  Issahaku Mahama  (partially sighted)     Lamashegu, Tamale GHS 150 Dagbani; first call asks his language
 *   0245100003  Rabi Abdulai     (Zuweira's daughter)    Kalpohin, Tamale GHS 60   English
 * Agents:
 *   1  Kofi Mensah      Aboabo Market          0245200001
 *   2  Wumpini Yakubu   Tamale Central Market  0245200002
 *
 * The hero's balance is 280 so the stage cash-out of 50 ends on "Your balance is 230 cedis" (BRIEF.md).
 * Her history: opening balance, then 20 cedis sent to Issahaku yesterday (so today's limit is untouched).
 *
 * Runs once, only when there are no wallets. Separate from {@link com.tidewise.seed.DemoDataSeeder}, which
 * skips whenever collectors exist; the H2 file database keeps both between runs.
 */
@Component
public class WalletDemoSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(WalletDemoSeeder.class);

    public static final String HERO_PHONE = "0245100001";
    public static final String PARTIAL_PHONE = "0245100002";
    public static final String HELPER_PHONE = "0245100003";

    private final TideWiseProperties props;
    private final WalletProperties walletProps;
    private final WalletRepository wallets;
    private final WalletTxRepository txs;
    private final AgentRepository agents;
    private final PasswordEncoder encoder;
    private final Clock clock;

    public WalletDemoSeeder(TideWiseProperties props, WalletProperties walletProps, WalletRepository wallets,
                            WalletTxRepository txs, AgentRepository agents, PasswordEncoder encoder, Clock clock) {
        this.props = props;
        this.walletProps = walletProps;
        this.wallets = wallets;
        this.txs = txs;
        this.agents = agents;
        this.encoder = encoder;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Sample wallets all have PIN 1234: only ever create them in demo mode.
        if (props.seed() == null || !props.seed().enabled() || props.demo() == null || !props.demo().enabled()) return;
        seed();
    }

    /** Public so tests can seed on demand. Does nothing if any wallet exists. */
    @Transactional
    public boolean seed() {
        if (wallets.count() > 0) return false;
        Instant now = clock.instant();
        Instant twoDaysAgo = now.minus(Duration.ofDays(2));
        Instant yesterday = now.minus(Duration.ofDays(1));
        String pinHash = encoder.encode(walletProps.demoPin());

        Wallet hero = wallet("Zuweira Abdulai", HERO_PHONE, "Aboabo, Tamale", Language.EN, pinHash);
        Wallet partial = wallet("Issahaku Mahama", PARTIAL_PHONE, "Lamashegu, Tamale", Language.DAG, pinHash);
        Wallet helper = wallet("Rabi Abdulai", HELPER_PHONE, "Kalpohin, Tamale", Language.EN, pinHash);
        // Zuweira and Rabi have chosen a language already, so the stage demo goes straight to the menu.
        // Issahaku hasn't: his first call asks for English or Dagbani.
        hero.setLanguageChosen(true);
        helper.setLanguageChosen(true);
        hero.setTrustedContactName("Rabi");
        hero.setTrustedContactPhone(helper.getPhone());

        deposit(hero, "300", twoDaysAgo);
        deposit(partial, "130", twoDaysAgo);
        deposit(helper, "60", twoDaysAgo);

        // Yesterday: Zuweira sent Issahaku 20 cedis.
        String ref = Codes.receipt();
        BigDecimal twenty = Money.of(20);
        hero.setBalance(Money.of(hero.getBalance().subtract(twenty)));
        partial.setBalance(Money.of(partial.getBalance().add(twenty)));
        tx(hero, WalletTx.Type.SEND_OUT, twenty, "Issahaku at Lamashegu, Tamale", partial.getPhone(), ref, yesterday);
        tx(partial, WalletTx.Type.SEND_IN, twenty, "Zuweira at Aboabo, Tamale", hero.getPhone(), ref, yesterday);

        agent("Kofi Mensah", "Aboabo Market", "0245200001");
        agent("Wumpini Yakubu", "Tamale Central Market", "0245200002");

        // Never log the PIN or its hash.
        log.info("Seeded 3 sample wallets and 2 sample agents (TideWise Voice prototype)");
        return true;
    }

    private Wallet wallet(String name, String phone, String place, Language lang, String pinHash) {
        Wallet w = new Wallet();
        w.setName(name);
        w.setPhone(PhoneNumbers.normalize(phone));
        w.setPlace(place);
        w.setLanguage(lang);
        w.setPinHash(pinHash);
        w.setBalance(Money.ZERO);
        w.setCreatedAt(clock.instant());
        return wallets.save(w);
    }

    private void deposit(Wallet w, String amount, Instant at) {
        BigDecimal amt = Money.of(new BigDecimal(amount));
        w.setBalance(Money.of(w.getBalance().add(amt)));
        tx(w, WalletTx.Type.DEPOSIT, amt, "Opening balance (sample)", null, Codes.receipt(), at);
    }

    private void tx(Wallet w, WalletTx.Type type, BigDecimal amt, String counterparty, String counterpartyPhone,
                    String ref, Instant at) {
        WalletTx t = new WalletTx();
        t.setWallet(w);
        t.setType(type);
        t.setAmount(amt);
        t.setBalanceAfter(Money.of(w.getBalance()));
        t.setCounterpartyName(counterparty);
        t.setCounterpartyPhone(counterpartyPhone);
        t.setReceipt(ref);
        t.setCreatedAt(at);
        txs.save(t);
    }

    private void agent(String name, String place, String phone) {
        Agent a = new Agent();
        a.setName(name);
        a.setPlace(place);
        a.setPhone(PhoneNumbers.normalize(phone));
        agents.save(a);
    }
}

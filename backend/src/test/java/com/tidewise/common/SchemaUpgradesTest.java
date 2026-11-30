package com.tidewise.common;

import com.tidewise.wallet.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A database created before SEND_HELD existed (as the live H2 file was) must still accept it after start-up.
 * Reproduces the "Value not permitted for column" failure, then checks the upgrade fixes it.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:schema-upgrades;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class SchemaUpgradesTest {
    // Its own in-memory database: this test puts an old ENUM column back, which must never leak into other tests.

    @Autowired SchemaUpgrades upgrades;
    @Autowired JdbcTemplate jdbc;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired WalletService walletService;

    String typeOf(String table, String column) {
        return jdbc.queryForObject("select data_type from information_schema.columns where lower(table_name) = ? "
                + "and lower(column_name) = ?", String.class, table, column);
    }

    @Test
    void anOldEnumColumnIsOpenedSoNewValuesFit() {
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);

        // How the column looked in a database made before cooling-off existed
        jdbc.execute("ALTER TABLE wallet_txs ALTER COLUMN type SET DATA TYPE ENUM('CASHOUT','DEPOSIT','SEND_IN','SEND_OUT')");
        assertThat(typeOf("wallet_txs", "type")).startsWithIgnoringCase("enum");

        assertThat(upgrades.upgrade()).isGreaterThanOrEqualTo(1);
        assertThat(typeOf("wallet_txs", "type")).isEqualToIgnoringCase("character varying");
        assertThat(upgrades.upgrade()).isZero();   // nothing left to do the second time

        seeder.seed();
        WalletService.Outcome o = walletService.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("201"), "1234");
        assertThat(o.held()).isTrue();             // inserted a SEND_HELD row without "Value not permitted"
        assertThat(walletService.cancelHeld(HERO_PHONE, o.transferId())).isNotNull();   // and a SEND_REFUND row
    }
}

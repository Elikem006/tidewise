package com.tidewise.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

/**
 * Keeps enum columns open to new values on databases that already exist.
 *
 * Hibernate stores {@code @Enumerated(STRING)} columns as a fixed list of allowed values (an ENUM type on H2,
 * a CHECK constraint on Postgres), and {@code ddl-auto=update} never widens that list. So adding a value
 * (a new wallet transaction type, a new language) breaks every database created before it: inserts fail with
 * "Value not permitted". This turns those columns into plain text on H2 and drops the check on Postgres.
 * Safe to run on every start; a failure is logged, never fatal.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SchemaUpgrades implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaUpgrades.class);

    /** table, column, varchar length: every enum column whose list of values has grown. */
    static final List<String[]> OPEN_ENUM_COLUMNS = List.of(
            new String[]{"wallet_txs", "type", "16"},
            new String[]{"wallets", "language", "8"},
            new String[]{"traders", "language", "8"}
    );

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public SchemaUpgrades(DataSource dataSource) {
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public void run(ApplicationArguments args) {
        upgrade();
    }

    /** Returns how many columns were changed. */
    public int upgrade() {
        String db;
        try (Connection c = dataSource.getConnection()) {
            db = c.getMetaData().getDatabaseProductName().toLowerCase();
        } catch (Exception e) {
            log.warn("Schema upgrades skipped: {}", e.getMessage());
            return 0;
        }
        int changed = 0;
        for (String[] col : OPEN_ENUM_COLUMNS) {
            try {
                if (db.contains("h2") && isH2Enum(col[0], col[1])) {
                    jdbc.execute("ALTER TABLE " + col[0] + " ALTER COLUMN " + col[1] + " SET DATA TYPE VARCHAR(" + col[2] + ")");
                    changed++;
                } else if (db.contains("postgres")) {
                    jdbc.execute("ALTER TABLE IF EXISTS " + col[0] + " DROP CONSTRAINT IF EXISTS " + col[0] + "_" + col[1] + "_check");
                }
            } catch (RuntimeException e) {
                log.warn("Schema upgrade of {}.{} skipped: {}", col[0], col[1], e.getMessage());
            }
        }
        if (changed > 0) log.info("Schema upgrades: opened {} enum column(s) to new values", changed);
        return changed;
    }

    private boolean isH2Enum(String table, String column) {
        List<String> types = jdbc.queryForList(
                "select data_type from information_schema.columns where lower(table_name) = ? and lower(column_name) = ?",
                String.class, table, column);
        return !types.isEmpty() && types.get(0).toUpperCase().startsWith("ENUM");
    }
}

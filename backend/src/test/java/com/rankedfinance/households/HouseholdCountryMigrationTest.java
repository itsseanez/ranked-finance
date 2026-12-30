package com.rankedfinance.households;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestMigrations;
import com.rankedfinance.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs V45 against a database that stopped at V44 with a US and a Canadian household in it. It uses
 * its own throwaway database inside the shared container, so the app's database is untouched.
 */
@SpringJUnitConfig(TestcontainersConfiguration.class)
class HouseholdCountryMigrationTest {

    @Autowired PostgreSQLContainer postgres;

    // Country moves from users to households (spec, Data model): USD -> US, CAD -> CA.
    @Test
    void countryBackfilledFromHomeCurrency() throws Exception {
        String db = "m45_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect(urlFor("rankedfinance"));
                Statement s = admin.createStatement()) {
            s.execute("create database " + db);
        }
        String url = urlFor(db);
        TestMigrations.migrate(url, "44");
        UUID us = UUID.randomUUID();
        UUID ca = UUID.randomUUID();
        try (Connection c = connect(url);
                Statement s = c.createStatement()) {
            s.execute(
                    "insert into households (id, name, home_currency) values ('"
                            + us
                            + "', 'Us', 'USD'), ('"
                            + ca
                            + "', 'Ca', 'CAD')");
        }

        TestMigrations.migrate(url, null);

        try (Connection c = connect(url);
                Statement s = c.createStatement()) {
            assertThat(text(s, "select country from households where id = '" + us + "'"))
                    .isEqualTo("US");
            assertThat(text(s, "select country from households where id = '" + ca + "'"))
                    .isEqualTo("CA");
            assertThat(columns(s, "users"))
                    .contains("birth_year", "sex", "living_situation")
                    .doesNotContain("marital_status", "country");
            // V47 drops the admin's reference-person setting: the app picks the person itself.
            assertThat(columns(s, "households"))
                    .contains("country")
                    .doesNotContain("reference_user_id");
        }
    }

    private static List<String> columns(Statement s, String table) throws Exception {
        try (ResultSet rs =
                s.executeQuery(
                        "select column_name from information_schema.columns"
                                + " where table_schema = current_schema() and table_name = '"
                                + table
                                + "'")) {
            List<String> names = new ArrayList<>();
            while (rs.next()) {
                names.add(rs.getString(1));
            }
            return names;
        }
    }

    private static String text(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private String urlFor(String db) {
        return postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
    }

    private static Connection connect(String url) throws Exception {
        return DriverManager.getConnection(url, "rankedfinance", "rankedfinance");
    }
}

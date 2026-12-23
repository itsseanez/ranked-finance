package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.user.UserRepository;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TransactionSearchControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;

    UUID ownerId;
    UUID household;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
        UUID checking =
                accounts.insertManual(
                        household,
                        ownerId,
                        new NewManualAccount(
                                "Checking",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, merchant, merchant_key)
                        values (:id, :h, :a, :p, :date, -4.50, 'USD', false, 'card', 'Cafe', 'CAFE')
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", checking)
                .param("p", id.toString())
                .param("date", LocalDate.parse("2026-11-03"))
                .update();
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void aGuestMaySearch() throws Exception {
        UUID guest = TestOwner.addMember(jdbc, household, "guest@example.com", "Guest");
        jdbc.sql("update household_members set role = 'guest' where user_id = :id")
                .param("id", guest)
                .update();

        mvc.perform(
                        get("/api/v1/search/transactions?q=caf")
                                .with(asGuest(guest, "guest@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hits.length()").value(1))
                .andExpect(jsonPath("$.hits[0].merchantName").value("Cafe"))
                .andExpect(jsonPath("$.merchantKey").value("CAFE"));
    }

    @Test
    void limitIsClampedToTheAllowedRange() throws Exception {
        mvc.perform(
                        get("/api/v1/search/transactions?q=caf&limit=500")
                                .with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hits.length()").value(1));
    }

    @Test
    void aPersonWithNoHouseholdGets409() throws Exception {
        UUID nobody = TestOwner.createPerson(jdbc, "nobody@example.com", "Nobody");
        jdbc.sql("update users set current_household_id = null where id = :id")
                .param("id", nobody)
                .update();
        jdbc.sql("delete from household_members where user_id = :id").param("id", nobody).update();

        mvc.perform(
                        get("/api/v1/search/transactions?q=caf")
                                .with(asAdmin(nobody, "nobody@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("no_household"));
    }
}

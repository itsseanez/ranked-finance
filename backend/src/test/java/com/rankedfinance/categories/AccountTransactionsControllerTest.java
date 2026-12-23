package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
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
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccountTransactionsControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;

    UUID ownerId;
    UUID checking;
    RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
        owner = asAdmin(ownerId, TestOwner.EMAIL);
        checking =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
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
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID add(String date, String amount, String merchant) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, merchant)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'card', :m)
                        """)
                .param("id", id)
                .param("a", checking)
                .param("p", id.toString())
                .param("date", LocalDate.parse(date))
                .param("amount", new BigDecimal(amount))
                .param("m", merchant)
                .update();
        return id;
    }

    @Test
    void returnsRowsMonthsAndANextCursor() throws Exception {
        add("2026-11-03", "-4.50", "Cafe");
        add("2026-11-02", "10.00", "Refund");
        add("2026-10-30", "-1.00", "Shop");

        mvc.perform(get("/api/v1/accounts/" + checking + "/transactions?limit=2").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].merchant").value("Cafe"))
                .andExpect(jsonPath("$.months[0].month").value("2026-11"))
                .andExpect(jsonPath("$.months[0].moneyIn").value("10.00"))
                .andExpect(jsonPath("$.months[0].moneyOut").value("4.50"))
                .andExpect(jsonPath("$.months[0].count").value(2))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
    }

    @Test
    void searchNarrowsTheRows() throws Exception {
        add("2026-11-03", "-4.50", "Cafe");
        add("2026-11-02", "-3.00", "Shop");

        mvc.perform(get("/api/v1/accounts/" + checking + "/transactions?q=caf").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void anotherUsersAccountIsNotFound() throws Exception {
        add("2026-11-03", "-4.50", "Cafe");
        RequestPostProcessor stranger =
                asAdmin(
                        TestOwner.createPerson(jdbc, "stranger@example.com", "Stranger"),
                        "stranger@example.com");

        mvc.perform(get("/api/v1/accounts/" + checking + "/transactions").with(stranger))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mvc.perform(get("/api/v1/accounts/" + UUID.randomUUID() + "/transactions").with(owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void aBadCursorIsAValidationError() throws Exception {
        mvc.perform(get("/api/v1/accounts/" + checking + "/transactions?cursor=zzz").with(owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    void aroundReturnsThePageWithTheRowAndIsNotFoundForAnotherAccount() throws Exception {
        UUID row = add("2026-11-03", "-4.50", "Cafe");
        UUID savings =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Savings",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));

        mvc.perform(get("/api/v1/accounts/" + checking + "/transactions?around=" + row).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(row.toString()));
        mvc.perform(get("/api/v1/accounts/" + savings + "/transactions?around=" + row).with(owner))
                .andExpect(status().isNotFound());
    }
}

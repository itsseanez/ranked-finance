package com.rankedfinance.plan;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// A full-context test like the other controller tests: sign-in, CSRF, and the real rules.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class PlanControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired PlanRepository plan;
    @Autowired IncomeSourceRepository incomeSources;

    UUID ownerId;
    UUID household;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(asAdmin(ownerId, TestOwner.EMAIL))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private UUID account(String name, AccountKind kind, String apr) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, ownerId),
                ownerId,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        "USD",
                        apr == null ? null : new BigDecimal(apr),
                        null,
                        UpdateReminder.MONTHLY));
    }

    @Test
    void createGoalAndReadItsId() throws Exception {
        UUID savings = account("Savings", AccountKind.CASH, null);

        String body =
                send(
                                post("/api/v1/plan/goals"),
                                """
                                {"name":"  New car  ","targetAmount":"12000","accountId":"%s",\
                                "afterRank":"bronze"}
                                """
                                        .formatted(savings))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.id").exists())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        PlanGoal goal = plan.goals(household).getFirst();
        assertThat(body).contains(goal.id().toString());
        assertThat(goal.name()).isEqualTo("New car");
        assertThat(goal.targetAmount()).isEqualByComparingTo("12000.00");
        assertThat(goal.accountId()).isEqualTo(savings);

        send(patch("/api/v1/plan/goals/" + goal.id()), "{\"clearAccount\":true,\"name\":\"Car\"}")
                .andExpect(status().isNoContent());
        assertThat(plan.goals(household).getFirst().accountId()).isNull();
        assertThat(plan.goals(household).getFirst().name()).isEqualTo("Car");

        send(put("/api/v1/plan/goals/" + goal.id() + "/position"), "{\"index\":0}")
                .andExpect(status().isNoContent());
        assertThat(plan.goals(household).getFirst().afterRank()).isNull();

        send(delete("/api/v1/plan/goals/" + goal.id()), "").andExpect(status().isNoContent());
        send(delete("/api/v1/plan/goals/" + goal.id()), "")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void goalNeedsANameAndAPositiveAmount() throws Exception {
        send(post("/api/v1/plan/goals"), "{\"name\":\"   \",\"targetAmount\":\"10\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        send(post("/api/v1/plan/goals"), "{\"name\":\"Trip\",\"targetAmount\":\"0\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("targetAmount"));
        send(
                        post("/api/v1/plan/goals"),
                        "{\"name\":\"Trip\",\"targetAmount\":\"5\",\"afterRank\":\"nope\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("afterRank"));
        assertThat(plan.goals(household)).isEmpty();
    }

    @Test
    void goalCantUseTheEmergencyFundOrADebt() throws Exception {
        UUID fund = account("Fund", AccountKind.CASH, null);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        UUID debt = account("Card", AccountKind.DEBT, "20");

        for (UUID blocked : new UUID[] {fund, debt}) {
            send(
                            post("/api/v1/plan/goals"),
                            "{\"name\":\"Trip\",\"targetAmount\":\"5\",\"accountId\":\"%s\"}"
                                    .formatted(blocked))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("accountId"))
                    .andExpect(
                            jsonPath("$.errors[0].message")
                                    .value("A goal can't use your emergency fund or a debt."));
        }
    }

    @Test
    void renamingAGoalWhoseAccountClosedKeepsTheAccount() throws Exception {
        UUID savings = account("Savings", AccountKind.CASH, null);
        UUID other = account("Old", AccountKind.CASH, null);
        UUID id = plan.insertGoal(household, "Car", new BigDecimal("5000.00"), null, savings, null);
        jdbc.sql("update accounts set closed_on = date '2026-12-01' where id in (:ids)")
                .param("ids", List.of(savings, other))
                .update();

        // The dialog sends the account the goal already has: it was allowed when it was linked.
        send(
                        patch("/api/v1/plan/goals/" + id),
                        "{\"name\":\"New car\",\"accountId\":\"%s\"}".formatted(savings))
                .andExpect(status().isNoContent());
        assertThat(plan.goals(household).getFirst().name()).isEqualTo("New car");
        assertThat(plan.goals(household).getFirst().accountId()).isEqualTo(savings);

        // Switching to a different closed account is still refused.
        send(patch("/api/v1/plan/goals/" + id), "{\"accountId\":\"%s\"}".formatted(other))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
    }

    // The plan is the household's: a private loan counts toward none of it, so it takes no route.
    @Test
    void aPrivateLoanTakesNoRoute() throws Exception {
        UUID low = account("Car", AccountKind.DEBT, "3.5");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", low)
                .update();

        send(put("/api/v1/plan/loans/" + low + "/route"), "{\"route\":\"build_cover\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("route"));
        assertThat(plan.routes(household)).isEmpty();
    }

    @Test
    void routeOnlyForLowRateLoans() throws Exception {
        UUID low = account("Car", AccountKind.DEBT, "3.5");
        UUID high = account("Card", AccountKind.DEBT, "22");

        send(put("/api/v1/plan/loans/" + low + "/route"), "{\"route\":\"build_cover\"}")
                .andExpect(status().isNoContent());
        assertThat(plan.routes(household)).containsEntry(low, LoanRoute.BUILD_COVER);

        send(put("/api/v1/plan/loans/" + high + "/route"), "{\"route\":\"pay_off\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("route"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("Only a loan under 5% can be covered."));

        send(put("/api/v1/plan/payoff-order"), "{\"payoffOrder\":\"smallest_balance\"}")
                .andExpect(status().isNoContent());
        assertThat(plan.payoffOrder(household)).isEqualTo(PayoffOrder.SMALLEST_BALANCE);
    }

    @Test
    void unauthenticatedIs401() throws Exception {
        mvc.perform(
                        post("/api/v1/plan/goals")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/plan/payoff-order").with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/plan")).andExpect(status().isUnauthorized());
    }

    // A new owner with nothing linked: the route starts at Iron's "add an account".
    @Test
    void getPlanReturnsSections() throws Exception {
        mvc.perform(get("/api/v1/plan").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.payoffOrder").value("highest_apr"))
                .andExpect(jsonPath("$.freePerMonth").value((Object) null))
                .andExpect(jsonPath("$.reached.length()").value(0))
                .andExpect(jsonPath("$.route[0].kind").value("rank"))
                .andExpect(jsonPath("$.route[0].rank").value("iron"))
                .andExpect(jsonPath("$.route[0].steps[0].id").value("iron:add_account"))
                .andExpect(jsonPath("$.route[0].steps[0].kind").value("rank"))
                .andExpect(jsonPath("$.route[0].steps[0].number").value(1))
                .andExpect(jsonPath("$.route[0].steps[0].status").value("now"))
                .andExpect(jsonPath("$.route[0].steps[0].projection").value("unknown"))
                .andExpect(jsonPath("$.route[1].rank").value("bronze"))
                .andExpect(jsonPath("$.route[1].steps[0].action").value("choose_emergency_fund"))
                .andExpect(jsonPath("$.route[1].steps[0].status").value("next"))
                .andExpect(jsonPath("$.incomeMode").value("history"))
                .andExpect(jsonPath("$.incomeSummary.length()").value(0))
                .andExpect(jsonPath("$.extraPay").value((Object) null))
                .andExpect(jsonPath("$.workMore").value((Object) null));
    }

    @Test
    void getPlanNamesTheIncomeItCountsOn() throws Exception {
        incomeSources.insert(
                household,
                IncomeSourceBuilder.source()
                        .name("Bar")
                        .pays(IncomeType.TIPS, PaySchedule.WEEKLY, "600.00")
                        .details());

        mvc.perform(get("/api/v1/plan").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomeMode").value("steady"))
                .andExpect(jsonPath("$.incomeSummary[0].name").value("Bar"))
                .andExpect(jsonPath("$.incomeSummary[0].monthlyAmount").value("2400.00"))
                .andExpect(jsonPath("$.incomeSummary[0].estimatedShiftPay").value("120.00"));
    }
}

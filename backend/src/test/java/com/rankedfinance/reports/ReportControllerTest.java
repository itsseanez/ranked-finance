package com.rankedfinance.reports;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.HouseholdRepository;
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

// A full-context test like the other controller tests: the sign-in and CurrentUser plumbing is
// what makes the 401 and the owner's id real.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class ReportControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired HouseholdRepository households;

    UUID ownerId;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private RequestPostProcessor owner() {
        return asAdmin(ownerId, TestOwner.EMAIL);
    }

    @Test
    void unauthenticatedIs401() throws Exception {
        for (String path :
                new String[] {
                    "/api/v1/reports",
                    "/api/v1/reports/spending.csv",
                    "/api/v1/reports/income.csv",
                    "/api/v1/reports/transactions",
                    "/api/v1/reports/transactions/summary",
                    "/api/v1/reports/merchants",
                    "/api/v1/reports/tags/" + UUID.randomUUID(),
                    "/api/v1/reports/tags/" + UUID.randomUUID() + ".csv",
                    "/api/v1/reports/recaps",
                    "/api/v1/reports/recaps/monthly/2026-10",
                    "/api/v1/reports/recaps/monthly/2026-10.csv",
                    "/api/v1/reports/recaps/yearly/2025",
                    "/api/v1/reports/recaps/yearly/2025.csv"
                }) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void badRangeIs400OnFieldRange() throws Exception {
        mvc.perform(
                        get("/api/v1/reports")
                                .param("range", "custom:2026-03-05..2026-03-01")
                                .with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("range"));
    }

    @Test
    void theReportCarriesTheHouseholdsToday() throws Exception {
        households.setTimeZone(TestOwner.householdOf(jdbc, ownerId), "America/Los_Angeles");
        // FixedClock's 04:30 UTC on Nov 28 is still Nov 27 in Los Angeles.
        mvc.perform(get("/api/v1/reports").param("range", "month:2026-10").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.today").value("2026-11-27"))
                .andExpect(jsonPath("$.from").value("2026-10-01"))
                .andExpect(jsonPath("$.to").value("2026-10-31"));
    }

    @Test
    void unknownAccountIs400() throws Exception {
        mvc.perform(
                        get("/api/v1/reports")
                                .param("accountId", UUID.randomUUID().toString())
                                .with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
        mvc.perform(get("/api/v1/reports").param("accountId", "not-a-uuid").with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
    }

    @Test
    void unknownCategoryIs400() throws Exception {
        mvc.perform(get("/api/v1/reports").param("categoryKey", "food.caviar").with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryKey"));
    }

    @Test
    void aMerchantNoTransactionHasIsAnEmptyReport() throws Exception {
        // A saved report keeps its merchant filter even after that merchant's transactions are
        // gone, so the report shows nothing rather than failing.
        mvc.perform(get("/api/v1/reports").param("merchantKey", "NOWHERE").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashFlow.spending").value("0.00"))
                .andExpect(jsonPath("$.spending.groups.length()").value(0))
                .andExpect(jsonPath("$.spending.topMerchants.length()").value(0));
    }

    @Test
    void aGroupKeyIsAcceptedAsACategoryFilter() throws Exception {
        mvc.perform(get("/api/v1/reports").param("categoryKey", "food").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.range").value("last_12_months"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.cashFlow.spending").value("0.00"));
    }

    @Test
    void drillDownRejectsABadMonth() throws Exception {
        mvc.perform(get("/api/v1/reports/transactions").param("month", "2026-1").with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("month"));
        mvc.perform(get("/api/v1/reports/transactions").param("month", "2026-10").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void summaryRejectsAnUnknownGroupKey() throws Exception {
        mvc.perform(
                        get("/api/v1/reports/transactions/summary")
                                .param("groupKey", "unknown_group")
                                .with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("groupKey"));
    }

    @Test
    void csvHasHeaderAndAttachmentName() throws Exception {
        mvc.perform(
                        get("/api/v1/reports/income-spending.csv")
                                .param("range", "custom:2026-10-01..2026-10-31")
                                .with(owner()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(
                        header().string(
                                        "Content-Disposition",
                                        "attachment; filename=\"ranked-finance-income-spending-"
                                                + "2026-10-01-2026-10-31.csv\""))
                .andExpect(
                        content()
                                .string(
                                        startsWith(
                                                "\uFEFF"
                                                        + "day,income,spending,saved,saved_so_far\r\n"
                                                        + "2026-10-01,0.00,0.00,0.00,0.00\r\n")));
    }

    @Test
    void spendingCsvHasNameColumns() throws Exception {
        mvc.perform(get("/api/v1/reports/spending.csv").with(owner()))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        startsWith(
                                                "\uFEFFgroup,group_name,category,category_name,"
                                                        + "merchant,amount,previous,"
                                                        + "monthly_average\r\n")));
    }

    @Test
    void noMerchantParamWorksOnTransactionsAndSummary() throws Exception {
        mvc.perform(
                        get("/api/v1/reports/transactions")
                                .param("flow", "income")
                                .param("noMerchant", "true")
                                .with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(
                        get("/api/v1/reports/transactions/summary")
                                .param("flow", "income")
                                .param("noMerchant", "true")
                                .with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void incomeCsvHasHeaderAndAttachmentName() throws Exception {
        mvc.perform(
                        get("/api/v1/reports/income.csv")
                                .param("range", "custom:2026-10-01..2026-10-31")
                                .with(owner()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(
                        header().string(
                                        "Content-Disposition",
                                        "attachment; filename=\"ranked-finance-income-"
                                                + "2026-10-01-2026-10-31.csv\""))
                .andExpect(
                        content()
                                .string(
                                        startsWith(
                                                "\uFEFF"
                                                        + "grouping,key,name,amount,"
                                                        + "transactions\r\n")));
    }

    @Test
    void aHugeYearIs400NotA500() throws Exception {
        mvc.perform(get("/api/v1/reports").param("range", "year:1000000000").with(owner()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("range"));
    }

    @Test
    void anUnknownCsvSectionIs404() throws Exception {
        mvc.perform(get("/api/v1/reports/budget.csv").with(owner()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void anUnknownTagIs400OnEveryReport() throws Exception {
        for (String path :
                new String[] {
                    "/api/v1/reports",
                    "/api/v1/reports/spending.csv",
                    "/api/v1/reports/transactions",
                    "/api/v1/reports/transactions/summary"
                }) {
            for (String tag : new String[] {"not-a-uuid", UUID.randomUUID().toString()}) {
                mvc.perform(get(path).param("tagId", tag).with(owner()))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errors[0].field").value("tagId"));
            }
            mvc.perform(get(path).param("untagged", "true").with(owner()))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void aMissingTagsPageIs404() throws Exception {
        String missing = "/api/v1/reports/tags/" + UUID.randomUUID();
        mvc.perform(get(missing).with(owner())).andExpect(status().isNotFound());
        mvc.perform(get(missing + ".csv").with(owner())).andExpect(status().isNotFound());
    }

    @Test
    void recapsOpenAndDownload() throws Exception {
        String recaps = "/api/v1/reports/recaps";
        mvc.perform(get(recaps).with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.today").value("2026-11-27"))
                .andExpect(jsonPath("$.months.length()").value(0));
        mvc.perform(get(recaps + "/monthly/2026-10").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-10"))
                .andExpect(jsonPath("$.summary.spending").value("0.00"));
        mvc.perform(get(recaps + "/yearly/2026").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yearToDate").value(true));
        for (var file :
                java.util.Map.of(
                                "/monthly/2026-10.csv", "ranked-finance-monthly-recap-2026-10.csv",
                                "/yearly/2025.csv", "ranked-finance-yearly-recap-2025.csv")
                        .entrySet()) {
            mvc.perform(get(recaps + file.getKey()).with(owner()))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("text/csv;charset=UTF-8"))
                    .andExpect(
                            header().string(
                                            "Content-Disposition",
                                            "attachment; filename=\"" + file.getValue() + "\""))
                    .andExpect(content().string(startsWith("\uFEFFsection,key,name,")));
        }
    }

    @Test
    void aRecapOfNoSuchPeriodIs400OnItsField() throws Exception {
        for (String bad :
                new String[] {
                    "monthly/2026-11", "monthly/2026-13", "monthly/2026-11.csv", "monthly/x"
                }) {
            mvc.perform(get("/api/v1/reports/recaps/" + bad).with(owner()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("month"));
        }
        for (String bad :
                new String[] {"yearly/2027", "yearly/x", "yearly/99999999999", "yearly/2027.csv"}) {
            mvc.perform(get("/api/v1/reports/recaps/" + bad).with(owner()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("year"));
        }
    }
}

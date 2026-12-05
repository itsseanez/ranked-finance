package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PlaidClientTest {

    private static final String SECRET = "s3cr3t-0123456789abcdef0123456789";

    private MockRestServiceServer server;
    private PlaidClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var props =
                new PlaidProperties("client-id-123", SECRET, "sandbox", false, null, null, null);
        client = new PlaidClient(builder, props);
    }

    @Test
    void credentialsGoInHeadersNotTheBody() {
        server.expect(requestTo("https://sandbox.plaid.com/item/get"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("PLAID-CLIENT-ID", "client-id-123"))
                .andExpect(header("PLAID-SECRET", SECRET))
                .andExpect(header("Plaid-Version", "2020-09-14"))
                .andExpect(content().string(not(containsString(SECRET))))
                .andExpect(content().string(not(containsString("client-id-123"))))
                .andExpect(content().string(containsString("\"access_token\":\"tok\"")))
                .andRespond(
                        withSuccess(
                                "{\"item\":{\"item_id\":\"it1\",\"institution_id\":\"ins_1\"},"
                                        + "\"unknown_field\":1,\"request_id\":\"r1\"}",
                                MediaType.APPLICATION_JSON));

        var response = client.itemGet("tok");

        assertThat(response.item().itemId()).isEqualTo("it1");
        server.verify();
    }

    @Test
    void productionEnvUsesTheProductionHost() {
        RestClient.Builder builder = RestClient.builder();
        var prodServer = MockRestServiceServer.bindTo(builder).build();
        var props = new PlaidProperties("c", SECRET, "production", true, null, null, null);
        var prod = new PlaidClient(builder, props);
        prodServer
                .expect(requestTo("https://production.plaid.com/item/remove"))
                .andRespond(withSuccess("{\"request_id\":\"r\"}", MediaType.APPLICATION_JSON));

        prod.itemRemove("tok");

        prodServer.verify();
    }

    @Test
    void subCentAmountsAreReadExactly() {
        server.expect(requestTo("https://sandbox.plaid.com/transactions/sync"))
                .andExpect(content().string(not(containsString("\"cursor\""))))
                .andExpect(content().string(containsString("\"count\":500")))
                .andRespond(
                        withSuccess(
                                "{\"added\":[{\"transaction_id\":\"t1\",\"account_id\":\"a1\","
                                        + "\"amount\":12.202726,\"iso_currency_code\":\"USD\","
                                        + "\"date\":\"2026-12-05\",\"pending\":false,"
                                        + "\"name\":\"X\"}],\"modified\":[],\"removed\":[],"
                                        + "\"has_more\":false,\"next_cursor\":\"c2\"}",
                                MediaType.APPLICATION_JSON));

        var page = client.transactionsSync("tok", null, 500);

        assertThat(page.added().get(0).amount()).isEqualTo(new BigDecimal("12.202726"));
        assertThat(page.hasMore()).isFalse();
        assertThat(page.nextCursor()).isEqualTo("c2");
    }

    @Test
    void plaidErrorKeepsItsCodeButNotItsMessage() {
        server.expect(requestTo("https://sandbox.plaid.com/accounts/get"))
                .andRespond(
                        withStatus(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(
                                        "{\"error_type\":\"ITEM_ERROR\","
                                                + "\"error_code\":\"ITEM_LOGIN_REQUIRED\","
                                                + "\"error_message\":\"secret-detail-xyz\","
                                                + "\"request_id\":\"req123\"}"));

        assertThatThrownBy(() -> client.accountsGet("tok"))
                .isInstanceOfSatisfying(
                        PlaidApiException.class,
                        e -> {
                            assertThat(e.status()).isEqualTo(400);
                            assertThat(e.errorType()).isEqualTo("ITEM_ERROR");
                            assertThat(e.errorCode()).isEqualTo("ITEM_LOGIN_REQUIRED");
                            assertThat(e.requestId()).isEqualTo("req123");
                            assertThat(e.getMessage())
                                    .contains("ITEM_LOGIN_REQUIRED")
                                    .doesNotContain("secret-detail-xyz");
                        });
    }

    @Test
    void serverErrorIsUnavailable() {
        server.expect(requestTo("https://sandbox.plaid.com/accounts/get"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.accountsGet("tok"))
                .isInstanceOf(PlaidUnavailableException.class);
    }

    @Test
    void liabilitiesParseFromSnakeCaseWithMissingArrays() {
        server.expect(requestTo("https://sandbox.plaid.com/liabilities/get"))
                .andRespond(
                        withSuccess(
                                "{\"liabilities\":{\"credit\":[{\"account_id\":\"c1\","
                                        + "\"aprs\":[{\"apr_type\":\"purchase_apr\","
                                        + "\"apr_percentage\":24.99,"
                                        + "\"balance_subject_to_apr\":10.5}],"
                                        + "\"minimum_payment_amount\":null}],"
                                        + "\"line_of_credit\":[{\"account_id\":\"h1\","
                                        + "\"interest_rate\":{\"percentage\":8.25}}]}}",
                                MediaType.APPLICATION_JSON));

        var terms = PlaidLiabilities.terms(client.liabilitiesGet("tok"));

        assertThat(terms.get("c1").apr()).isEqualTo(new BigDecimal("24.990"));
        assertThat(terms.get("c1").minimumPayment()).isNull();
        assertThat(terms.get("h1").apr()).isEqualTo(new BigDecimal("8.250"));
    }
}

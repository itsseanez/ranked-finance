package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.sync.ProviderEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PlaidWebhookParserTest {

    private final PlaidWebhookParser parser = new PlaidWebhookParser();

    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static String simple(String type, String code) {
        return "{\"webhook_type\":\""
                + type
                + "\",\"webhook_code\":\""
                + code
                + "\",\"item_id\":\"item-1\"}";
    }

    static Stream<Arguments> rows() {
        return Stream.of(
                Arguments.of(
                        simple("TRANSACTIONS", "SYNC_UPDATES_AVAILABLE"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        simple("TRANSACTIONS", "INITIAL_UPDATE"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        simple("TRANSACTIONS", "HISTORICAL_UPDATE"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        simple("TRANSACTIONS", "DEFAULT_UPDATE"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        simple("LIABILITIES", "DEFAULT_UPDATE"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        simple("ITEM", "LOGIN_REPAIRED"),
                        new ProviderEvent.SyncAvailable("item-1")),
                Arguments.of(
                        "{\"webhook_type\":\"ITEM\",\"webhook_code\":\"ERROR\",\"item_id\":\"item-1\","
                                + "\"error\":{\"error_code\":\"ITEM_LOGIN_REQUIRED\"}}",
                        new ProviderEvent.LoginRequired("item-1")),
                Arguments.of(
                        "{\"webhook_type\":\"ITEM\",\"webhook_code\":\"PENDING_DISCONNECT\","
                                + "\"item_id\":\"item-1\",\"disconnect_time\":\"2026-12-20T00:00:00Z\"}",
                        new ProviderEvent.DisconnectSoon(
                                "item-1", Instant.parse("2026-12-20T00:00:00Z"))),
                Arguments.of(
                        "{\"webhook_type\":\"ITEM\",\"webhook_code\":\"PENDING_EXPIRATION\","
                                + "\"item_id\":\"item-1\",\"consent_expiration_time\":\"2027-01-01T00:00:00Z\"}",
                        new ProviderEvent.DisconnectSoon(
                                "item-1", Instant.parse("2027-01-01T00:00:00Z"))),
                Arguments.of(
                        simple("ITEM", "USER_PERMISSION_REVOKED"),
                        new ProviderEvent.Revoked("item-1")),
                Arguments.of(
                        simple("ITEM", "USER_ACCOUNT_REVOKED"),
                        new ProviderEvent.Revoked("item-1")),
                Arguments.of(
                        simple("ITEM", "NEW_ACCOUNTS_AVAILABLE"),
                        new ProviderEvent.NewAccountsAvailable("item-1")),
                Arguments.of(
                        simple("INVESTMENTS_TRANSACTIONS", "HISTORICAL_UPDATE"),
                        new ProviderEvent.Ignored("INVESTMENTS_TRANSACTIONS/HISTORICAL_UPDATE")));
    }

    @ParameterizedTest
    @MethodSource("rows")
    void mapsWebhookToEvent(String json, ProviderEvent expected) {
        assertThat(parser.parse(body(json))).isEqualTo(expected);
    }

    @Test
    void otherItemErrorIsIgnored() {
        String json =
                "{\"webhook_type\":\"ITEM\",\"webhook_code\":\"ERROR\",\"item_id\":\"item-1\","
                        + "\"error\":{\"error_code\":\"INSTITUTION_DOWN\"}}";
        assertThat(parser.parse(body(json))).isEqualTo(new ProviderEvent.Ignored("ITEM/ERROR"));
    }

    @Test
    void notJsonThrows() {
        assertThatThrownBy(() -> parser.parse(body("not json")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

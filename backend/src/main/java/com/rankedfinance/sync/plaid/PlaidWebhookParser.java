package com.rankedfinance.sync.plaid;

import com.rankedfinance.sync.ProviderEvent;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Turns a signature-verified Plaid webhook body into a {@link ProviderEvent}. */
class PlaidWebhookParser {

    private static final Set<String> TRANSACTION_CODES =
            Set.of(
                    "SYNC_UPDATES_AVAILABLE",
                    "INITIAL_UPDATE",
                    "HISTORICAL_UPDATE",
                    "DEFAULT_UPDATE");

    private final JsonMapper json = JsonMapper.builder().build();

    ProviderEvent parse(byte[] verifiedBody) {
        JsonNode root;
        try {
            root = json.readTree(verifiedBody);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Webhook body is not JSON");
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Webhook body is not a JSON object");
        }
        String type = text(root, "webhook_type");
        String code = text(root, "webhook_code");
        String itemId = text(root, "item_id");
        ProviderEvent ignored = new ProviderEvent.Ignored(type + "/" + code);

        return switch (type + "/" + code) {
            case "LIABILITIES/DEFAULT_UPDATE", "ITEM/LOGIN_REPAIRED" ->
                    new ProviderEvent.SyncAvailable(itemId);
            case "ITEM/ERROR" ->
                    "ITEM_LOGIN_REQUIRED".equals(text(root.path("error"), "error_code"))
                            ? new ProviderEvent.LoginRequired(itemId)
                            : ignored;
            case "ITEM/PENDING_DISCONNECT" -> disconnect(root, itemId, "disconnect_time", ignored);
            case "ITEM/PENDING_EXPIRATION" ->
                    disconnect(root, itemId, "consent_expiration_time", ignored);
            case "ITEM/USER_PERMISSION_REVOKED", "ITEM/USER_ACCOUNT_REVOKED" ->
                    new ProviderEvent.Revoked(itemId);
            case "ITEM/NEW_ACCOUNTS_AVAILABLE" -> new ProviderEvent.NewAccountsAvailable(itemId);
            default ->
                    "TRANSACTIONS".equals(type) && TRANSACTION_CODES.contains(code)
                            ? new ProviderEvent.SyncAvailable(itemId)
                            : ignored;
        };
    }

    private static ProviderEvent disconnect(
            JsonNode root, String itemId, String field, ProviderEvent fallback) {
        String when = text(root, field);
        if (when == null) {
            return fallback;
        }
        try {
            return new ProviderEvent.DisconnectSoon(itemId, Instant.parse(when));
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isString() ? v.asString() : null;
    }
}

package com.rankedfinance.sync.plaid;

import com.rankedfinance.sync.SandboxCipher;
import com.rankedfinance.sync.TokenCipher;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sandbox-only helper for the Milestone 2b end-to-end run. Lives in test sources so it never ships.
 * Not run by any test.
 *
 * <pre>
 * ./mvnw -q test-compile exec:java -Dexec.classpathScope=test \
 *   -Dexec.mainClass=com.rankedfinance.sync.plaid.SandboxTool \
 *   -Dexec.args="&lt;command&gt; &lt;connection-id&gt;"
 * </pre>
 *
 * Commands: reset-login, create-transactions, fire-webhook &lt;code&gt;, item-get. Reads PLAID_ENV
 * (must be sandbox), PLAID_CLIENT_ID, PLAID_SECRET, ENCRYPTION_KEY, optional
 * ENCRYPTION_KEY_VERSION, and DB_URL / DB_USER / DB_PASSWORD (dev defaults). It never prints the
 * access token, the secret, the key, or the item id, and prints only Plaid's error_code on failure.
 */
public final class SandboxTool {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String HOST = "https://sandbox.plaid.com";

    private SandboxTool() {}

    public static void main(String[] args) throws Exception {
        if (!"sandbox".equals(System.getenv("PLAID_ENV"))) {
            fail("Refusing to run: PLAID_ENV must be exactly 'sandbox'.");
        }
        if (args.length < 2) {
            fail(
                    "Usage: <reset-login|create-transactions|fire-webhook <code>|item-get>"
                            + " <connection-id>  (fire-webhook: code then connection id)");
        }
        String command = args[0];
        String code = null;
        String connectionId;
        if (command.equals("fire-webhook")) {
            if (args.length < 3) {
                fail("Usage: fire-webhook <code> <connection-id>");
            }
            code = args[1];
            connectionId = args[2];
        } else {
            connectionId = args[1];
        }
        String clientId = required("PLAID_CLIENT_ID");
        String secret = required("PLAID_SECRET");
        String key = required("ENCRYPTION_KEY");
        int keyVersion = Integer.parseInt(env("ENCRYPTION_KEY_VERSION", "1"));
        UUID id;
        try {
            id = UUID.fromString(connectionId);
        } catch (IllegalArgumentException e) {
            fail("The connection id must be a UUID.");
            return;
        }

        String token = loadToken(id, SandboxCipher.create(key, keyVersion));
        Plaid plaid = new Plaid(clientId, secret);
        switch (command) {
            case "reset-login" -> {
                plaid.post("/sandbox/item/reset_login", Map.of("access_token", token));
                System.out.println("reset_login done: expect an ITEM/ERROR webhook shortly.");
            }
            case "create-transactions" -> {
                String today = LocalDate.now().toString();
                plaid.post(
                        "/sandbox/transactions/create",
                        Map.of(
                                "access_token",
                                token,
                                "transactions",
                                List.of(
                                        txn(today, "Sandbox Coffee", "4.25"),
                                        txn(today, "Sandbox Groceries", "37.80"))));
                System.out.println("Created 2 transactions dated " + today + ".");
            }
            case "fire-webhook" -> {
                // ITEM codes need webhook_type ITEM; SYNC_UPDATES_AVAILABLE is a TRANSACTIONS code.
                String type = code.equals("SYNC_UPDATES_AVAILABLE") ? "TRANSACTIONS" : "ITEM";
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("access_token", token);
                body.put("webhook_type", type);
                body.put("webhook_code", code);
                plaid.post("/sandbox/item/fire_webhook", body);
                System.out.println("Fired " + type + "/" + code + ".");
            }
            case "item-get" -> {
                JsonNode root = plaid.post("/item/get", Map.of("access_token", token));
                JsonNode item = root.path("item");
                System.out.println("products: " + item.path("products"));
                System.out.println("billed_products: " + item.path("billed_products"));
                JsonNode error = item.path("error");
                System.out.println(
                        "error: " + (error.isObject() ? error.path("error_code") : "null"));
            }
            default -> fail("Unknown command: " + command);
        }
    }

    private static Map<String, Object> txn(String date, String description, String amount) {
        return Map.of(
                "date_transacted", date,
                "date_posted", date,
                "amount", new java.math.BigDecimal(amount),
                "description", description,
                "iso_currency_code", "USD");
    }

    private static String loadToken(UUID id, TokenCipher cipher) throws Exception {
        String url = env("DB_URL", "jdbc:postgresql://localhost:5432/rankedfinance");
        String user = env("DB_USER", "rankedfinance_app");
        String password = env("DB_PASSWORD", "rankedfinance_app");
        try (Connection db = DriverManager.getConnection(url, user, password);
                PreparedStatement ps =
                        db.prepareStatement(
                                "select encrypted_credential from connections"
                                        + " where id = ? and provider = 'plaid'")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    fail("No Plaid connection with that id.");
                }
                try {
                    return cipher.decrypt(rs.getBytes(1));
                } catch (IllegalStateException e) {
                    fail("Could not decrypt the credential (wrong ENCRYPTION_KEY or version?).");
                    return null;
                }
            }
        } catch (java.sql.SQLException e) {
            fail("Database error (SQLState " + e.getSQLState() + ").");
            return null;
        }
    }

    /** Minimal Plaid caller: errors surface only as error_code. */
    private record Plaid(String clientId, String secret) {

        JsonNode post(String path, Map<String, Object> body) {
            try {
                HttpRequest request =
                        HttpRequest.newBuilder(URI.create(HOST + path))
                                .header("Content-Type", "application/json")
                                .header("PLAID-CLIENT-ID", clientId)
                                .header("PLAID-SECRET", secret)
                                .header("Plaid-Version", PlaidClient.PLAID_VERSION)
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                JSON.writeValueAsString(body),
                                                StandardCharsets.UTF_8))
                                .build();
                HttpResponse<String> response =
                        HttpClient.newHttpClient()
                                .send(request, HttpResponse.BodyHandlers.ofString());
                JsonNode root = JSON.readTree(response.body());
                if (response.statusCode() / 100 != 2) {
                    fail(
                            "Plaid returned HTTP "
                                    + response.statusCode()
                                    + ", error_code="
                                    + root.path("error_code").asString("unknown"));
                }
                return root;
            } catch (java.io.IOException | InterruptedException e) {
                fail("Could not reach Plaid (" + e.getClass().getSimpleName() + ").");
                return null;
            }
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            fail(name + " is not set.");
        }
        return value;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}

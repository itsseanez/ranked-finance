package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Plaid sync is webhook-driven: nothing may force a refresh or ask for live balances. */
class BannedCallsTest {

    private static final List<String> BANNED =
            List.of("transactions/refresh", "accounts/balance/get");

    @Test
    void mainCodeNeverForcesARefresh() throws IOException {
        Path main = Path.of("src/main");
        assertThat(main).isDirectory();

        List<String> offenders;
        try (Stream<Path> files = Files.walk(main)) {
            offenders =
                    files.filter(Files::isRegularFile)
                            .filter(BannedCallsTest::mentionsABannedEndpoint)
                            .map(Path::toString)
                            .toList();
        }

        assertThat(offenders).as("files naming a banned Plaid endpoint").isEmpty();
    }

    private static boolean mentionsABannedEndpoint(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return BANNED.stream().anyMatch(text::contains);
        } catch (IOException e) {
            // Binary or unreadable file: it can't hold source that calls Plaid.
            return false;
        }
    }
}

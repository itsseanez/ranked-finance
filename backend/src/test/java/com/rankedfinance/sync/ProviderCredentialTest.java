package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ProviderCredentialTest {

    private static final String SECRET = "access-sandbox-0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    @Test
    void toStringIsRedacted() {
        var credential = new ProviderCredential(SECRET);

        assertThat(credential.toString())
                .doesNotContain(SECRET)
                .isEqualTo("ProviderCredential[redacted]");
        assertThat("credential: " + credential).doesNotContain(SECRET);
        assertThat(List.of(credential).toString()).doesNotContain(SECRET);
        assertThat(new ConnectMode.Reconnect(credential).toString()).doesNotContain(SECRET);
    }
}

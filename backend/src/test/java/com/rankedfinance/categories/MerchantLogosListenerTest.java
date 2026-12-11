package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.sync.MerchantLogosOffered;
import com.rankedfinance.sync.MerchantLogosOffered.OfferedLogo;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class MerchantLogosListenerTest {

    /** A MerchantLogos whose store blocks until released, standing in for slow downloads. */
    static class BlockingLogos extends MerchantLogos {
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(1);

        BlockingLogos() {
            super(null, null, null, null);
        }

        @Override
        public void store(UUID userId, List<OfferedLogo> offered) {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            done.countDown();
        }
    }

    @Test
    void handlerReturnsWithoutWaitingForTheDownloads() throws Exception {
        BlockingLogos logos = new BlockingLogos();
        MerchantLogosListener listener = new MerchantLogosListener(logos);
        MerchantLogosOffered event =
                new MerchantLogosOffered(
                        UUID.randomUUID(), List.of(new OfferedLogo("Kroger", null, "u")));

        // Run the handler on another thread so a blocking handler fails the test instead of
        // hanging it.
        CompletableFuture<Void> call = CompletableFuture.runAsync(() -> listener.on(event));
        try {
            call.get(1, TimeUnit.SECONDS);
        } finally {
            logos.release.countDown();
        }

        assertThat(logos.done.await(5, TimeUnit.SECONDS)).isTrue();
    }
}

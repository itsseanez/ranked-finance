package com.rankedfinance.categories;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Downloads a provider's logo PNG, guarding against SSRF (the server being tricked into fetching an
 * internal address). Only https URLs on allowlisted hosts, no redirects, a short timeout, a size
 * cap, and the body must be a PNG. Logs never include the URL or an exception message.
 */
@Component
public class LogoDownloader {

    private static final Logger log = LoggerFactory.getLogger(LogoDownloader.class);

    static final int MAX_BYTES = 262144;
    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };

    // One shared daemon thread that closes stalled downloads at their deadline (never blocks JVM
    // exit).
    private static final ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(
                    r -> {
                        Thread t = new Thread(r, "logo-download-watchdog");
                        t.setDaemon(true);
                        return t;
                    });

    private final List<String> allowedHosts;
    private final Duration timeout;
    private final HttpClient client;

    // @Autowired tells Spring which constructor to use when a class has several; timeout is 5 s.
    @Autowired
    public LogoDownloader(MerchantLogoProperties properties) {
        this(properties, Duration.ofSeconds(5));
    }

    // Package-private so a test in the same package can shorten the timeout.
    LogoDownloader(MerchantLogoProperties properties, Duration timeout) {
        List<String> hosts =
                properties.allowedHosts() == null ? List.of() : properties.allowedHosts();
        this.allowedHosts =
                hosts.stream()
                        .filter(h -> h != null && !h.isBlank())
                        .map(h -> h.trim().toLowerCase(Locale.ROOT))
                        .toList();
        this.timeout = timeout;
        this.client =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(timeout)
                        .build();
    }

    /** True only for a parseable https URL on an allowed host, default port, no user-info. */
    public boolean allowed(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && host != null
                    && uri.getRawUserInfo() == null
                    && uri.getPort() == -1
                    && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return false;
        }
    }

    /** Downloads {@code url} when it is allowed; otherwise empty. Never throws. */
    public Optional<byte[]> fetch(String url) {
        return allowed(url) ? download(URI.create(url)) : Optional.empty();
    }

    /** No allowlist check here, so a test can point it at a local server. Never throws. */
    Optional<byte[]> download(URI uri) {
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
            HttpResponse<InputStream> response =
                    client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            // try-with-resources closes the stream, like a finally block that always runs.
            try (InputStream body = response.body()) {
                // request.timeout() only covers the headers, so one deadline covers the body read:
                // closing the stream at the deadline cancels the request and unblocks the read.
                long remaining = Math.max(0, deadline - System.nanoTime());
                ScheduledFuture<?> guard =
                        WATCHDOG.schedule(
                                () -> {
                                    try {
                                        body.close();
                                    } catch (IOException ignored) {
                                        // nothing more to do
                                    }
                                },
                                remaining,
                                TimeUnit.NANOSECONDS);
                try {
                    if (response.statusCode() != 200) {
                        return Optional.empty();
                    }
                    byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                    if (bytes.length > MAX_BYTES || !startsWithPngSignature(bytes)) {
                        return Optional.empty();
                    }
                    return Optional.of(bytes);
                } finally {
                    guard.cancel(false);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Merchant logo download was interrupted");
            return Optional.empty();
        } catch (IOException e) {
            log.warn("Merchant logo download failed");
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("Merchant logo download failed unexpectedly");
            return Optional.empty();
        }
    }

    private static boolean startsWithPngSignature(byte[] bytes) {
        return bytes.length >= PNG_SIGNATURE.length
                && Arrays.equals(
                        bytes, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
    }
}

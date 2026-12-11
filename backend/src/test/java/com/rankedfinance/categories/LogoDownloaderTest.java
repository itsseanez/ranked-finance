package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class LogoDownloaderTest {

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };

    private final LogoDownloader downloader =
            new LogoDownloader(
                    new MerchantLogoProperties(List.of("plaid-merchant-logos.plaid.com")));

    // HttpServer is the JDK's built-in equivalent of a tiny Express server; port 0 picks a free
    // port.
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private URI serve(String path, HttpHandler handler) throws IOException {
        if (server == null) {
            server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.start();
        }
        server.createContext(path, handler);
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    private static void respond(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            ex.getResponseBody().write(body);
        }
        ex.close();
    }

    private static byte[] realPng() throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void allowsAnAllowedHttpsHost() {
        assertThat(downloader.allowed("https://plaid-merchant-logos.plaid.com/walmart_1100.png"))
                .isTrue();
        assertThat(downloader.allowed("https://PLAID-merchant-logos.plaid.com/a.png")).isTrue();
        assertThat(downloader.allowed("HTTPS://plaid-merchant-logos.plaid.com/a.png")).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "http://plaid-merchant-logos.plaid.com/a.png",
                "https://evil.example/a.png",
                "https://plaid-merchant-logos.plaid.com.evil.example/a.png",
                "https://user@plaid-merchant-logos.plaid.com/a.png",
                "https://plaid-merchant-logos.plaid.com:8443/a.png",
                "not a url",
                "https://plaid-merchant-logos.plaid.com:443/a.png",
                "https://plaid-merchant-logos.plaid.com./a.png",
                "https://evil.example\\@plaid-merchant-logos.plaid.com/",
                "https://127.0.0.1/a.png"
            })
    void refusesEverythingElse(String url) {
        assertThat(downloader.allowed(url)).isFalse();
    }

    @Test
    void emptyAllowListAllowsNothing() {
        var none = new LogoDownloader(new MerchantLogoProperties(null));
        assertThat(none.allowed("https://plaid-merchant-logos.plaid.com/a.png")).isFalse();
        assertThat(none.fetch("https://plaid-merchant-logos.plaid.com/a.png")).isEmpty();
    }

    @Test
    void returnsAPng() throws Exception {
        byte[] png = realPng();
        URI uri = serve("/ok.png", ex -> respond(ex, 200, png));
        assertThat(downloader.download(uri)).contains(png);
    }

    @Test
    void refusesNonPng() throws Exception {
        URI uri = serve("/page", ex -> respond(ex, 200, "<html>".getBytes()));
        assertThat(downloader.download(uri)).isEmpty();
    }

    @Test
    void refusesOversized() throws Exception {
        byte[] big = Arrays.copyOf(PNG_SIGNATURE, PNG_SIGNATURE.length + 262144);
        URI uri = serve("/big.png", ex -> respond(ex, 200, big));
        assertThat(downloader.download(uri)).isEmpty();
    }

    @Test
    void acceptsExactlyTheLimit() throws Exception {
        byte[] max = Arrays.copyOf(PNG_SIGNATURE, 262144);
        URI uri = serve("/max.png", ex -> respond(ex, 200, max));
        assertThat(downloader.download(uri)).contains(max);
    }

    @Test
    void doesNotFollowRedirects() throws Exception {
        byte[] png = realPng();
        serve("/real.png", ex -> respond(ex, 200, png));
        URI uri =
                serve(
                        "/redirect",
                        ex -> {
                            ex.getResponseHeaders().add("Location", "/real.png");
                            respond(ex, 302, new byte[0]);
                        });
        assertThat(downloader.download(uri)).isEmpty();
    }

    @Test
    void refusesNon200() throws Exception {
        URI uri = serve("/missing", ex -> respond(ex, 404, new byte[0]));
        assertThat(downloader.download(uri)).isEmpty();
    }

    @Test
    void slowServerTimesOut() throws Exception {
        byte[] png = realPng();
        URI uri =
                serve(
                        "/slow.png",
                        ex -> {
                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            try {
                                respond(ex, 200, png);
                            } catch (IOException ignored) {
                                // the client already gave up
                            }
                        });
        var fast =
                new LogoDownloader(
                        new MerchantLogoProperties(List.of("plaid-merchant-logos.plaid.com")),
                        Duration.ofMillis(200));
        assertThat(fast.download(uri)).isEmpty();
    }

    @Test
    void stallAfterHeadersTimesOut() throws Exception {
        // Headers and the PNG signature arrive at once, then the server goes quiet.
        URI uri =
                serve(
                        "/stall.png",
                        ex -> {
                            try {
                                ex.sendResponseHeaders(200, 0);
                                ex.getResponseBody().write(PNG_SIGNATURE);
                                ex.getResponseBody().flush();
                                Thread.sleep(2000);
                            } catch (IOException | InterruptedException ignored) {
                                // the client gave up
                            }
                            ex.close();
                        });
        var fast =
                new LogoDownloader(
                        new MerchantLogoProperties(List.of("plaid-merchant-logos.plaid.com")),
                        Duration.ofMillis(300));
        long start = System.nanoTime();
        assertThat(fast.download(uri)).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1500));
    }
}

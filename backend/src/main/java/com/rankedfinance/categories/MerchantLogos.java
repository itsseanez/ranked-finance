package com.rankedfinance.categories;

import com.rankedfinance.sync.MerchantLogosOffered.OfferedLogo;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Downloads and stores the logo of each merchant a sync offered one for, with the tile color worked
 * out from the image. Runs after the sync committed, so nothing here may fail or slow the sync.
 */
@Service
public class MerchantLogos {

    private static final Logger log = LoggerFactory.getLogger(MerchantLogos.class);

    static final int MAX_PER_EVENT = 100;
    static final Duration RETRY_AFTER = Duration.ofDays(30);
    // A small PNG can decode to a huge bitmap, so the size is checked before decoding.
    static final int MAX_SIDE = 1024;

    private final LogoDownloader downloader;
    private final MerchantLogoRepository logos;
    private final Clock clock;
    private final TransactionTemplate newTransaction;

    public MerchantLogos(
            LogoDownloader downloader,
            MerchantLogoRepository logos,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.downloader = downloader;
        this.logos = logos;
        this.clock = clock;
        this.newTransaction = new TransactionTemplate(transactionManager);
        // During AFTER_COMMIT the finished sync transaction is still attached to the thread, and
        // work that joined it would never be committed. REQUIRES_NEW opens a separate transaction
        // (on its own connection) for each database call. Downloads run between those calls, with
        // no transaction or connection held.
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void store(UUID householdId, List<OfferedLogo> offered) {
        // First URL per merchant key, in the order offered.
        Map<String, String> urlByKey = new LinkedHashMap<>();
        for (OfferedLogo offer : offered) {
            String key = MerchantKey.of(offer.merchant(), offer.description());
            if (!key.isBlank()) {
                urlByKey.putIfAbsent(key, offer.url());
            }
        }
        if (urlByKey.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        Map<String, MerchantLogoRepository.Attempt> attempts =
                newTransaction.execute(status -> logos.attempts(householdId, urlByKey.keySet()));
        int started = 0;
        for (Map.Entry<String, String> entry : urlByKey.entrySet()) {
            MerchantLogoRepository.Attempt last = attempts.get(entry.getKey());
            // A stored logo is fetched once and never again; only a failure is retried.
            if (last != null
                    && (last.hasImage() || last.attemptedAt().isAfter(now.minus(RETRY_AFTER)))) {
                continue;
            }
            if (Thread.currentThread().isInterrupted()) {
                return; // shutting down: leave the rest untried, not failed
            }
            if (started++ >= MAX_PER_EVENT) {
                break;
            }
            try {
                saveOne(householdId, entry.getKey(), entry.getValue(), now);
            } catch (RuntimeException e) {
                // A fixed message; nothing from the exception is logged: it could carry a URL.
                log.warn("Could not store a merchant logo");
            }
        }
    }

    private void saveOne(UUID householdId, String key, String url, Instant now) {
        Optional<byte[]> bytes = downloader.fetch(url);
        if (Thread.currentThread().isInterrupted()) {
            return; // the fetch was cut short by shutdown, which says nothing about the merchant
        }
        BufferedImage image = bytes.map(MerchantLogos::decode).orElse(null);
        String color = image == null ? null : LogoTileColor.of(image).orElse(null);
        byte[] stored = image == null ? null : bytes.get();
        newTransaction.executeWithoutResult(
                status -> logos.save(householdId, key, stored, color, now));
    }

    /** The decoded image, or null when it isn't a readable image or is too large to decode. */
    private static BufferedImage decode(byte[] bytes) {
        // The memory-cache stream never writes a temp file, unlike ImageIO.createImageInputStream.
        try (ImageInputStream in =
                new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReadersByFormatName("png");
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
                    return null;
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}

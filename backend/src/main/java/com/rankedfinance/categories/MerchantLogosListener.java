package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.sync.MerchantLogosOffered;
import com.rankedfinance.user.UserRepository;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Stores the logos a sync offered, once the sync's transaction has committed. The downloads run on
 * this class's own single background thread (like handing work to a worker with a bounded queue),
 * so a slow logo host never holds up the sync's caller.
 */
@Component
public class MerchantLogosListener implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(MerchantLogosListener.class);

    static final int QUEUE_SIZE = 20;

    private final MerchantLogos merchantLogos;
    private final UserRepository users;
    private final ExecutorService executor;

    // @Autowired tells Spring which constructor to use when a class has several.
    @Autowired
    public MerchantLogosListener(MerchantLogos merchantLogos, UserRepository users) {
        this(
                merchantLogos,
                users,
                new ThreadPoolExecutor(
                        1,
                        1,
                        0,
                        TimeUnit.MILLISECONDS,
                        new ArrayBlockingQueue<>(QUEUE_SIZE),
                        r -> {
                            Thread t = new Thread(r, "merchant-logos");
                            t.setDaemon(true);
                            return t;
                        }));
    }

    // Package-private so a test can pass its own executor.
    MerchantLogosListener(
            MerchantLogos merchantLogos, UserRepository users, ExecutorService executor) {
        this.merchantLogos = merchantLogos;
        this.users = users;
        this.executor = executor;
    }

    // AFTER_COMMIT holds the event until the publisher's transaction has committed, like running
    // a callback after `await db.commit()`. The sync is already saved, so nothing here may reach
    // it: the work is queued and the call returns. A full queue drops the event; each merchant is
    // tried again the next time it appears in a sync.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(MerchantLogosOffered event) {
        try {
            executor.execute(
                    () -> {
                        try {
                            // Temporary until the sync task puts the household on the event: the
                            // person's current household, the one the sync wrote their rows to
                            // (V35's fill trigger). This thread has no request, so the household
                            // is set for it here.
                            users.currentHouseholdId(event.userId())
                                    .ifPresent(
                                            householdId ->
                                                    HouseholdContext.run(
                                                            householdId,
                                                            () ->
                                                                    merchantLogos.store(
                                                                            householdId,
                                                                            event.logos())));
                        } catch (RuntimeException e) {
                            log.warn("Could not store merchant logos after a sync");
                        }
                    });
        } catch (RejectedExecutionException e) {
            log.warn("Skipped storing merchant logos because earlier ones are still downloading");
        }
    }

    // Spring calls this when the application shuts down.
    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}

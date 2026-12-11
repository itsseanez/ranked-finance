package com.rankedfinance.categories;

import com.rankedfinance.sync.MerchantLogosOffered;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Stores the logos a sync offered, once the sync's transaction has committed. */
@Component
public class MerchantLogosListener {

    private static final Logger log = LoggerFactory.getLogger(MerchantLogosListener.class);

    private final MerchantLogos merchantLogos;

    public MerchantLogosListener(MerchantLogos merchantLogos) {
        this.merchantLogos = merchantLogos;
    }

    // AFTER_COMMIT holds the event until the publisher's transaction has committed, like running
    // a callback after `await db.commit()`. The sync is already saved, so a failure here must not
    // reach it: it is logged and the logo is tried again on a later sync.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(MerchantLogosOffered event) {
        try {
            merchantLogos.store(event.userId(), event.logos());
        } catch (RuntimeException e) {
            log.warn("Could not store merchant logos after a sync");
        }
    }
}

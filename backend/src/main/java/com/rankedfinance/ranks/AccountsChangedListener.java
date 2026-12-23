package com.rankedfinance.ranks;

import com.rankedfinance.accounts.AccountsChanged;
import com.rankedfinance.common.HouseholdContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Works out the rank right after an account change commits, so the owner doesn't wait for the next
 * scheduled run to see what a new account, balance, or setting did. It matters most on the first
 * day, when each step of setting up moves the rank at once.
 */
@Component
public class AccountsChangedListener {

    private static final Logger log = LoggerFactory.getLogger(AccountsChangedListener.class);

    private final RankDaily daily;
    private final TransactionTemplate newTransaction;

    public AccountsChangedListener(RankDaily daily, PlatformTransactionManager transactionManager) {
        this.daily = daily;
        this.newTransaction = new TransactionTemplate(transactionManager);
        // During AFTER_COMMIT the finished transaction is still attached to the thread, and work
        // that joined it would never be committed. REQUIRES_NEW opens a separate transaction (on
        // its own connection) for the evaluation.
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // AFTER_COMMIT holds the event until the publisher's transaction has committed, like running
    // a callback after `await db.commit()`. The change is already saved, so a failure here must
    // not reach the user's request: it is logged and the next scheduled run catches up.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(AccountsChanged event) {
        try {
            // In the changed household, whatever the thread was working in (a request, a job), so
            // the evaluation's connection carries that household.
            HouseholdContext.run(
                    event.householdId(),
                    () ->
                            newTransaction.executeWithoutResult(
                                    status -> daily.evaluate(event.householdId())));
        } catch (RuntimeException e) {
            // A fixed message; nothing from the exception is logged: it could carry ids.
            log.warn("Could not evaluate the rank after an account change");
        }
    }
}

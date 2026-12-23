package com.rankedfinance.accounts;

import java.time.LocalDate;
import java.util.UUID;

/**
 * An account as the API sends it. Money is a decimal string (ADR 0017), never a JSON number.
 * connectionId and connectionStatus are null for an account that isn't linked; possibleDuplicate is
 * the manual account this one may repeat, or null. address through linkedLoanId are for a property
 * (address, where its value came from, the estimate's range, the day it was valued, the loan
 * against it); they are null on other accounts. group is the Home card; inNetWorth says whether it
 * counts today, and notCountedReason why an open account doesn't ("currency" or "duplicate"; null
 * otherwise), by the same rule as Home. debtType is set on debts only, emergencyFund is true only
 * on a cash account, and monthlyContribution is set on investment kinds only. taxTreatment is the
 * effective value ("pre_tax" or "roth") on a retirement account and null on every other kind.
 * canDelete is always true since Dec 22, 2026 (any account can be deleted permanently); it stays so
 * v1 clients that read it keep working. visibility is "shared" or "private"; owner is the person
 * who owns the account (whoever added it, until they leave and it passes to an admin), and
 * ownedByYou says whether that is the person asking (only they can make it private or shared
 * again). addedBy is the person who added it, which never changes. A private account reaches no one
 * but its owner.
 */
public record AccountResponse(
        UUID id,
        String source,
        String name,
        String institutionName,
        String mask,
        String kind,
        String currency,
        String balance,
        LocalDate balanceAsOf,
        String apr,
        String minimumPayment,
        String updateReminder,
        boolean hidden,
        LocalDate closedOn,
        boolean needsUpdate,
        boolean canDelete,
        UUID connectionId,
        String connectionStatus,
        boolean kindConfirmed,
        AccountMatch possibleDuplicate,
        boolean closedByProvider,
        boolean needsApr,
        String address,
        String valuationSource,
        String valueLow,
        String valueHigh,
        LocalDate valuedOn,
        UUID linkedLoanId,
        String group,
        boolean inNetWorth,
        String notCountedReason,
        String debtType,
        boolean paysInFull,
        boolean emergencyFund,
        boolean primaryResidence,
        String monthlyContribution,
        String taxTreatment,
        String visibility,
        Owner owner,
        boolean ownedByYou,
        Owner addedBy) {

    /**
     * A person on the account (its owner, or who added it): their id and the name the household
     * sees. formerMember is true when they are no longer in the household, and id and displayName
     * are then null ("Added by a former member"): the household never sees the id of someone
     * outside it. hasPhoto says whether they have a profile photo ({@code GET
     * /api/v1/people/{id}/photo}), and photoVersion is the photo's version, to add as {@code ?v=}
     * so a change shows at once (null without a photo); always false and null for a former member.
     */
    public record Owner(
            UUID id,
            String displayName,
            boolean formerMember,
            boolean hasPhoto,
            String photoVersion) {

        /**
         * The person, or a former member when the household has no name for them (null), who never
         * shows a photo.
         */
        static Owner of(UUID id, String displayName, String photoVersion) {
            return displayName == null
                    ? new Owner(null, null, true, false, null)
                    : new Owner(id, displayName, false, photoVersion != null, photoVersion);
        }
    }
}

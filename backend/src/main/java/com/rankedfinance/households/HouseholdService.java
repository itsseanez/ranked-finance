package com.rankedfinance.households;

import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Household changes that write more than one table. */
@Service
class HouseholdService {

    private final HouseholdRepository households;
    private final MembershipRepository memberships;
    private final UserRepository users;

    HouseholdService(
            HouseholdRepository households,
            MembershipRepository memberships,
            UserRepository users) {
        this.households = households;
        this.memberships = memberships;
        this.users = users;
    }

    /**
     * Creates a household, makes the creator its admin, and makes it their last-used household.
     * {@code @Transactional} runs the method in one database transaction (like BEGIN/COMMIT around
     * it), so a household never exists without its admin.
     */
    @Transactional
    public UUID create(UUID creatorId, String name, String homeCurrency, ZoneId timeZone) {
        UUID id = createWithAdmin(creatorId, name, homeCurrency, timeZone);
        users.setCurrentHousehold(creatorId, id);
        return id;
    }

    /**
     * Creates a household with {@code adminId} as its admin, in the caller's transaction, without
     * making it anyone's last-used household. A null time zone stays unset, as a new install's
     * household is until the first admin's browser sends one.
     */
    UUID createWithAdmin(UUID adminId, String name, String homeCurrency, ZoneId timeZone) {
        UUID id = households.create(name, homeCurrency);
        if (timeZone != null) {
            households.setTimeZone(id, timeZone.getId());
        }
        memberships.add(id, adminId, Role.ADMIN);
        return id;
    }

    /** The default name of a person's own household: "Sam's household". */
    static String defaultName(String displayName) {
        return displayName + "'s household";
    }
}

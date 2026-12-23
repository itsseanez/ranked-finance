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
        UUID id = households.create(name, homeCurrency);
        households.setTimeZone(id, timeZone.getId());
        memberships.add(id, creatorId, Role.ADMIN);
        users.setCurrentHousehold(creatorId, id);
        return id;
    }
}

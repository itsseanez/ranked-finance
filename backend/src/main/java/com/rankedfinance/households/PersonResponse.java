package com.rankedfinance.households;

import com.rankedfinance.user.Role;
import java.util.UUID;

/**
 * One person in the household: the name the household sees (no email) and their role.
 *
 * @param you whether this is the person asking
 */
public record PersonResponse(UUID id, String displayName, Role role, boolean you) {}

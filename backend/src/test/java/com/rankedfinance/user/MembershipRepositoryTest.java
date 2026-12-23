package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.households.HouseholdRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, MembershipRepository.class, HouseholdRepository.class})
class MembershipRepositoryTest {

    @Autowired MembershipRepository memberships;
    @Autowired HouseholdRepository households;
    @Autowired JdbcClient jdbcClient;

    @Test
    void aPersonCanBeInTwoHouseholdsWithDifferentRoles() {
        UUID person = user("a@example.com");
        UUID mine = households.create("Mine", "USD");
        UUID theirs = households.create("Theirs", "USD");

        memberships.add(mine, person, Role.ADMIN);
        memberships.add(theirs, person, Role.GUEST);

        assertThat(memberships.role(mine, person)).contains(Role.ADMIN);
        assertThat(memberships.role(theirs, person)).contains(Role.GUEST);
        assertThat(memberships.householdsOf(person))
                .containsExactlyInAnyOrder(
                        new MembershipRepository.Membership(mine, "Mine", Role.ADMIN),
                        new MembershipRepository.Membership(theirs, "Theirs", Role.GUEST));
    }

    @Test
    void adminCountCountsOnlyAdmins() {
        UUID household = households.create("H", "USD");
        memberships.add(household, user("a@example.com"), Role.ADMIN);
        memberships.add(household, user("b@example.com"), Role.MEMBER);
        UUID guest = user("c@example.com");
        memberships.add(household, guest, Role.GUEST);
        assertThat(memberships.adminCount(household)).isEqualTo(1);

        memberships.setRole(household, guest, Role.ADMIN);
        assertThat(memberships.adminCount(household)).isEqualTo(2);
    }

    @Test
    void listsMembersAndRemovesOne() {
        UUID household = households.create("H", "USD");
        UUID a = user("a@example.com");
        UUID b = user("b@example.com");
        memberships.add(household, a, Role.ADMIN);
        memberships.add(household, b, Role.MEMBER);

        assertThat(memberships.members(household))
                .extracting(MembershipRepository.Member::userId, MembershipRepository.Member::role)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(a, Role.ADMIN),
                        org.assertj.core.groups.Tuple.tuple(b, Role.MEMBER));

        memberships.remove(household, b);
        assertThat(memberships.role(household, b)).isEmpty();
        assertThat(memberships.members(household)).hasSize(1);
    }

    private UUID user(String email) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql("insert into users (id, email, display_name) values (:id, :email, 'Name')")
                .param("id", id)
                .param("email", email)
                .update();
        return id;
    }
}

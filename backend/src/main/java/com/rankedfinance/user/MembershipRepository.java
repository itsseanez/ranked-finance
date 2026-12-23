package com.rankedfinance.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Who belongs to which household, and with what role ({@code household_members}). */
@Repository
public class MembershipRepository {

    /** One household a person belongs to, with their role in it. */
    public record Membership(UUID householdId, String name, Role role) {}

    /** One person in a household; hasPhoto says whether they have a profile photo. */
    public record Member(
            UUID userId, String displayName, String email, Role role, boolean hasPhoto) {}

    private final JdbcClient jdbcClient;

    public MembershipRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void add(UUID householdId, UUID userId, Role role) {
        jdbcClient
                .sql(
                        """
                        insert into household_members (household_id, user_id, role)
                        values (:household, :user, :role)
                        """)
                .param("household", householdId)
                .param("user", userId)
                .param("role", role.db())
                .update();
    }

    public Optional<Role> role(UUID householdId, UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select role from household_members
                        where household_id = :household and user_id = :user
                        """)
                .param("household", householdId)
                .param("user", userId)
                .query(String.class)
                .optional()
                .map(Role::fromDb);
    }

    /** Every household this person belongs to, oldest membership first. */
    public List<Membership> householdsOf(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select h.id, h.name, m.role
                        from household_members m
                        join households h on h.id = m.household_id
                        where m.user_id = :user
                        order by m.joined_at, h.id
                        """)
                .param("user", userId)
                .query(
                        (rs, rowNum) ->
                                new Membership(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("name"),
                                        Role.fromDb(rs.getString("role"))))
                .list();
    }

    public List<Member> members(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        select u.id, u.display_name, u.email, m.role,
                               exists (select 1 from user_photos p where p.user_id = u.id)
                                   as has_photo
                        from household_members m
                        join users u on u.id = m.user_id
                        where m.household_id = :household
                        order by m.joined_at, u.id
                        """)
                .param("household", householdId)
                .query(
                        (rs, rowNum) ->
                                new Member(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("display_name"),
                                        rs.getString("email"),
                                        Role.fromDb(rs.getString("role")),
                                        rs.getBoolean("has_photo")))
                .list();
    }

    public void setRole(UUID householdId, UUID userId, Role role) {
        jdbcClient
                .sql(
                        """
                        update household_members set role = :role
                        where household_id = :household and user_id = :user
                        """)
                .param("role", role.db())
                .param("household", householdId)
                .param("user", userId)
                .update();
    }

    public void remove(UUID householdId, UUID userId) {
        jdbcClient
                .sql("delete from household_members where household_id = :h and user_id = :u")
                .param("h", householdId)
                .param("u", userId)
                .update();
    }

    public int adminCount(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        select count(*) from household_members
                        where household_id = :household and role = 'admin'
                        """)
                .param("household", householdId)
                .query(Integer.class)
                .single();
    }
}

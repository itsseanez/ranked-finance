package com.rankedfinance.reports;

import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stored Reports layout (one per person, by {@code user_id}) and the household's saved reports
 * (by {@code household_id}). Setups are saved and returned as-is: the service validates and
 * reconciles them. {@code JdbcClient} is Spring's small SQL helper, a bit like a query function
 * with named parameters.
 */
@Repository
public class ReportSetupRepository {

    /** A saved report as stored. */
    public record SavedReportRow(UUID id, String name, ReportSetup setup, Instant updatedAt) {}

    private final JdbcClient jdbc;
    // Jackson turns the record into JSON text and back; same builder the other repositories use.
    private final JsonMapper json = JsonMapper.builder().build();

    public ReportSetupRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ReportSetup> layout(UUID userId) {
        return jdbc.sql("select setup from report_layouts where user_id = :userId")
                .param("userId", userId)
                .query((rs, n) -> read(rs.getString("setup")))
                .optional();
    }

    /** Inserts the layout, or replaces it when the user already has one. */
    public void saveLayout(UUID userId, ReportSetup setup) {
        jdbc.sql(
                        """
                        insert into report_layouts (user_id, setup)
                        values (:userId, cast(:setup as jsonb))
                        on conflict (user_id)
                        do update set setup = excluded.setup, updated_at = now()
                        """)
                .param("userId", userId)
                .param("setup", write(setup))
                .update();
    }

    public List<SavedReportRow> list(UUID householdId) {
        return jdbc.sql(
                        """
                        select id, name, setup, updated_at from saved_reports
                        where household_id = :householdId
                        order by lower(name), name
                        """)
                .param("householdId", householdId)
                .query((rs, n) -> row(rs))
                .list();
    }

    public Optional<SavedReportRow> find(UUID householdId, UUID id) {
        return jdbc.sql(
                        """
                        select id, name, setup, updated_at from saved_reports
                        where household_id = :householdId and id = :id
                        """)
                .param("householdId", householdId)
                .param("id", id)
                .query((rs, n) -> row(rs))
                .optional();
    }

    /** Saves a report for the household; {@code userId} records who saved it. */
    public UUID create(UUID householdId, UUID userId, String name, ReportSetup setup) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into saved_reports (id, household_id, user_id, name, setup)
                        values (:id, :householdId, :userId, :name, cast(:setup as jsonb))
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("userId", userId)
                .param("name", name)
                .param("setup", write(setup))
                .update();
        return id;
    }

    /** Returns false when the household has no report with that id. */
    public boolean update(UUID householdId, UUID id, String name, ReportSetup setup) {
        return jdbc.sql(
                                """
                                update saved_reports
                                set name = :name, setup = cast(:setup as jsonb), updated_at = now()
                                where household_id = :householdId and id = :id
                                """)
                        .param("householdId", householdId)
                        .param("id", id)
                        .param("name", name)
                        .param("setup", write(setup))
                        .update()
                > 0;
    }

    public boolean delete(UUID householdId, UUID id) {
        return jdbc.sql("delete from saved_reports where household_id = :householdId and id = :id")
                        .param("householdId", householdId)
                        .param("id", id)
                        .update()
                > 0;
    }

    public int count(UUID householdId) {
        return jdbc.sql("select count(*) from saved_reports where household_id = :householdId")
                .param("householdId", householdId)
                .query(Integer.class)
                .single();
    }

    /**
     * True when another of the household's reports has this name, ignoring case; pass the report's
     * own id as {@code exceptId} (or null) to leave it out.
     */
    public boolean nameTaken(UUID householdId, String name, UUID exceptId) {
        return jdbc.sql(
                        """
                        select exists (
                            select 1 from saved_reports
                            where household_id = :householdId and lower(name) = lower(:name)
                              and (cast(:exceptId as uuid) is null or id <> cast(:exceptId as uuid))
                        )
                        """)
                .param("householdId", householdId)
                .param("name", name)
                .param("exceptId", exceptId)
                .query(Boolean.class)
                .single();
    }

    private SavedReportRow row(ResultSet rs) throws java.sql.SQLException {
        return new SavedReportRow(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                read(rs.getString("setup")),
                rs.getTimestamp("updated_at").toInstant());
    }

    private String write(ReportSetup setup) {
        return json.writeValueAsString(setup);
    }

    private ReportSetup read(String text) {
        return json.readValue(text, ReportSetup.class);
    }
}

-- Each evaluated day now stores every rank's own outcome ('met', 'failed', or 'unverified'), keyed
-- by rank key, instead of one qualifying rank, so the buffer can give each rule its own grace
-- period. A day the app wasn't running is stored as skipped, with no statuses: it neither counts
-- toward a grace period nor cancels one.
alter table rank_days
    add column statuses jsonb,
    add column skipped boolean not null default false;

-- An install that ran M4 keeps its days: ranks at or below the stored qualifying rank were met
-- (ranks stacked, so each of them was met that day), and the rest failed. A day that qualified
-- for nothing is all failed. The ladder order is rank_definitions.position, not a constant.
-- backfill:start
update rank_days d
set statuses = (
    select jsonb_object_agg(
        r.key,
        case
            when r.position <= (
                select q.position from rank_definitions q where q.key = d.qualifying_rank)
            then 'met'
            else 'failed'
        end)
    from rank_definitions r);
-- backfill:end

alter table rank_days
    add constraint rank_days_statuses_or_skipped check (skipped or statuses is not null);

-- The buffer has no earn count, and the M4 fast drop for high-interest debt is gone.
alter table rank_days
    drop column qualifying_rank,
    drop column fast_drop_rank;

alter table rank_definitions
    drop column earn_days,
    drop column drop_days;

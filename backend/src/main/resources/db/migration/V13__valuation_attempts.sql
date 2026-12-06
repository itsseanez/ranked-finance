-- The day a home value lookup was last tried, so a failed refresh backs off to once a day.
-- counted_accounts is "select *", so it is dropped and recreated around the change (see V12).
drop view counted_accounts;

alter table accounts add column valuation_attempted_on date;

create view counted_accounts as select * from accounts where possible_duplicate_of is null;

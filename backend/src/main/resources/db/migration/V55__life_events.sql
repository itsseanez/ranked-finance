-- Life events (M5b, Dec 30, 2026): any goal can also carry what it changes about monthly spending
-- from its date on, such as rent starting or daycare ending. The plan's dates use the estimate until
-- it is retired; ranks never read it. The table keeps its row-level security, indexes, and grants.

-- A goal that only changes monthly spending has nothing to save for. V29's check on the amount was
-- never named, so it is looked up.
do $$
declare
  c text;
begin
  for c in
    select conname from pg_constraint
    where conrelid = 'plan_goals'::regclass and contype = 'c'
      and pg_get_constraintdef(oid) like '%target_amount >%'
  loop
    execute format('alter table plan_goals drop constraint %I', c);
  end loop;
end;
$$;

alter table plan_goals
  add column event_preset text check (event_preset is null or event_preset in
    ('move_out', 'new_car', 'baby', 'wedding', 'new_job', 'custom')),
  add column monthly_cost_change numeric(14, 2) not null default 0,  -- below 0 when a cost ends
  add column cost_change_retired_on date,  -- marked done by hand; it also retires with time
  add constraint plan_goals_target_amount_nonnegative check (target_amount >= 0),
  add constraint plan_goals_has_effect check (target_amount > 0 or monthly_cost_change <> 0),
  add constraint plan_goals_cost_change_needs_date
    check (monthly_cost_change = 0 or target_date is not null);

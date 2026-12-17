-- Which growth rate projected dates assume (Dec 12, 2026): the rates are data in ranks.json; this
-- is only the user's choice between them. Estimates never affect a rank.
alter table users
    add column estimate_view text not null default 'standard'
        check (estimate_view in ('conservative', 'standard', 'generous'));

-- Each rank's timing policy is data: how many days a held rank survives below its numbers, how
-- the rule reads them, and the window a rolling measure uses. ranks.json fills the real values at
-- startup; the defaults only cover rows that already exist.
alter table rank_definitions
    add column grace_days int not null default 14 check (grace_days >= 1),
    add column measure text not null default 'current',
    add column window_days int check (window_days >= 1);

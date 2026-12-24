alter table rank_definitions add column clear_days int not null default 14 check (clear_days >= 1);

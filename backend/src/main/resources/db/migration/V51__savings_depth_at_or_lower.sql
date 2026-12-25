-- Savings depth counts households at a rank or lower, not at it or higher as V50's header says:
-- among a group's households that hold rank or a lower one, share is the fraction that has saved at
-- least value (item: months or years of its own expenses). households is the survey households
-- behind that fraction and sample_size those at the rank or lower.

-- V50's rows meant something else. The repeatable peer benchmarks migration refills them.
delete from peer_benchmarks where metric = 'savings_depth';

-- Iron is a rank to fall to, so savings depth has rows for it; no other kind does.
alter table peer_benchmarks drop constraint peer_benchmarks_rank_check;
alter table peer_benchmarks add constraint peer_benchmarks_rank_check check (rank in (
    'iron', 'bronze', 'silver', 'gold', 'platinum', 'diamond', 'master', 'grandmaster', 'legend'));
alter table peer_benchmarks add constraint peer_benchmarks_savings_rank check (
  case when metric = 'savings_depth' then rank is not null else rank is distinct from 'iron' end);

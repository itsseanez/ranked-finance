-- One 7% after-inflation estimate replaced the three estimate views (Dec 22, 2026): the rate is
-- data in ranks.json, and there is no per-user choice left to store. Dropping a column needs no
-- grants; the check constraint goes with it.
alter table users
    drop column estimate_view;

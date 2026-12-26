-- The app now picks the household's comparison reference person itself (the oldest admin or
-- member with a birth year; spec 5C-2, Everything automatic after joining), so the admin's
-- setting from V45 goes.
drop index households_reference_user;
alter table households drop column reference_user_id;

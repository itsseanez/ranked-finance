-- Two rank changes can land on one date (a rank earned in the morning and lost when a card shows
-- up that afternoon), and the id is random, so the history needs its own write order. An identity
-- column numbers rows as they are inserted, like an auto-increment id.
alter table rank_history add column seq bigint generated always as identity;

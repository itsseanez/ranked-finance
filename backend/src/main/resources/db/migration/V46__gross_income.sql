-- Peer stats (5C-2). Yearly income before tax, part of each person's About you; null when not given.
-- The household sees it, and the peers package sums it over admins and members for the ratio rows.
alter table users add column gross_income_yearly numeric(14,2) check (gross_income_yearly >= 0);

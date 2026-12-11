-- How a retirement account is taxed when money comes out. Null means "use the default for the
-- kind" (pre-tax for a retirement account), so only a Roth, or a bank's clear answer, is stored.
alter table accounts add column tax_treatment text
    check (tax_treatment in ('pre_tax', 'roth'));

-- Accounts linked before V27 carry the bank's subtype in raw_subtype but no tax treatment. The same
-- mapping as TaxTreatment.fromSubtype, for retirement accounts the owner hasn't answered yet. Only
-- the Roth answer changes anything (null already counts as pre-tax); pre_tax is written so the
-- stored value matches what a new link would get.
-- backfill:start
update accounts
set tax_treatment = case
    when lower(raw_subtype) like '%roth%' then 'roth'
    else 'pre_tax'
end
where kind = 'retirement' and tax_treatment is null
  and (lower(raw_subtype) like '%roth%'
       or lower(raw_subtype) in ('401k', '403b', '457b', 'ira', 'sep ira', 'simple ira', 'keogh',
                                 'pension', 'profit sharing plan', 'thrift savings plan'));
-- backfill:end

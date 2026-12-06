-- The merchant key a rule matches against, stored so "Always do this for X" is one indexed update.
-- Null until the categorizer or MerchantKeyBackfill fills it.
alter table transactions add column merchant_key text;
create index transactions_user_merchant_key on transactions (user_id, merchant_key);

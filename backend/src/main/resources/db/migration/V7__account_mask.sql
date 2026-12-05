-- Plaid's mask is up to 4 characters and not always digits, so "last4" becomes "mask".
alter table accounts rename column last4 to mask;
alter table accounts drop constraint accounts_last4_check;
alter table accounts add constraint accounts_mask_check check (mask ~ '^[A-Za-z0-9]{1,4}$');

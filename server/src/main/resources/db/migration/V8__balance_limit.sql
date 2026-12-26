-- Many clients, browsers among them, read JSON numbers as doubles, which are exact only up to 2^53 - 1. A balance beyond
-- that would be shown wrong, so the ledger refuses to reach it.
alter table account
    add constraint account_balance_limit check (posted between -9007199254740991 and 9007199254740991);

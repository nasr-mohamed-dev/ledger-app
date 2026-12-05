-- Seed script: 4 accounts plus a small, internally consistent history.
-- Final balances below MUST equal opening balances +/- the seeded transfers.
--   Alice  5000.00 + 1200.00 - 300.50 = 5899.50
--   Bob    2500.00 + 300.50           = 2800.50
--   Carol 10000.00 - 1200.00          = 8800.00
--   Dave      0.00                    =    0.00   (useful for the insufficient-funds case)
--   Total                             = 17500.00

INSERT INTO accounts (id, account_number, owner_name, currency, balance) VALUES
    (1, 'EG-0001-0001', 'Alice Operating', 'EGP', 5899.50),
    (2, 'EG-0001-0002', 'Bob Savings',     'EGP', 2800.50),
    (3, 'EG-0001-0003', 'Carol Payroll',   'EGP', 8800.00),
    (4, 'EG-0001-0004', 'Dave Reserve',    'EGP',    0.00);

-- Explicit ids were used above, so move the identity past them.
ALTER TABLE accounts ALTER COLUMN id RESTART WITH 100;

-- Opening balances (no transfer behind them).
INSERT INTO ledger_entries (account_id, transfer_id, counterparty_account_id, entry_type, amount, balance_after, description, created_at) VALUES
    (1, NULL, NULL, 'CREDIT',  5000.00,  5000.00, 'Opening balance', TIMESTAMP WITH TIME ZONE '2026-10-01 09:00:00+00:00'),
    (2, NULL, NULL, 'CREDIT',  2500.00,  2500.00, 'Opening balance', TIMESTAMP WITH TIME ZONE '2026-10-01 09:00:00+00:00'),
    (3, NULL, NULL, 'CREDIT', 10000.00, 10000.00, 'Opening balance', TIMESTAMP WITH TIME ZONE '2026-10-01 09:00:00+00:00');

INSERT INTO transfers (id, source_account_id, destination_account_id, amount, idempotency_key, created_at) VALUES
    ('00000000-0000-0000-0000-000000000001', 3, 1, 1200.00, NULL, TIMESTAMP WITH TIME ZONE '2026-10-15 11:30:00+00:00'),
    ('00000000-0000-0000-0000-000000000002', 1, 2,  300.50, NULL, TIMESTAMP WITH TIME ZONE '2026-11-05 14:10:00+00:00');

INSERT INTO ledger_entries (account_id, transfer_id, counterparty_account_id, entry_type, amount, balance_after, description, created_at) VALUES
    (3, '00000000-0000-0000-0000-000000000001', 1, 'DEBIT',  1200.00, 8800.00, 'Transfer to EG-0001-0001',   TIMESTAMP WITH TIME ZONE '2026-10-15 11:30:00+00:00'),
    (1, '00000000-0000-0000-0000-000000000001', 3, 'CREDIT', 1200.00, 6200.00, 'Transfer from EG-0001-0003', TIMESTAMP WITH TIME ZONE '2026-10-15 11:30:00+00:00'),
    (1, '00000000-0000-0000-0000-000000000002', 2, 'DEBIT',   300.50, 5899.50, 'Transfer to EG-0001-0002',   TIMESTAMP WITH TIME ZONE '2026-11-05 14:10:00+00:00'),
    (2, '00000000-0000-0000-0000-000000000002', 1, 'CREDIT',  300.50, 2800.50, 'Transfer from EG-0001-0001', TIMESTAMP WITH TIME ZONE '2026-11-05 14:10:00+00:00');

-- Vaultly Performance Benchmark Bulk Seeder
-- Default: 500,000 transactions (~1,000,000 ledger_entry rows) across 21 funds
-- Usage: psql -v tx_count=500000 -U postgres -d vaultly_perf_db -f perf/seed.sql

\if :{?tx_count}
\else
  \set tx_count 500000
\endif

\timing on

TRUNCATE TABLE
    ledger_entry,
    ledger_transaction,
    ledger_accounts,
    fund_member_roles,
    fund_members,
    funds,
    users
CASCADE;

-- 1. Seed 22 deterministic users (password = 'PerfPass123!', BCrypt strength 10)
INSERT INTO users (id, username, email, password, display_name, system_role)
VALUES
    ('00000000-0000-0000-0000-000000000100'::uuid, 'perf_owner',   'perf_owner@vaultly.local',   '$2a$10$CcQMhgNaJ4LG0WNZJ52Bxe/SFkmwFa/UMRcIDuCXQS7zpzwxL4jNe', 'Perf Owner',   'USER'),
    ('00000000-0000-0000-0000-000000000101'::uuid, 'perf_manager', 'perf_manager@vaultly.local', '$2a$10$CcQMhgNaJ4LG0WNZJ52Bxe/SFkmwFa/UMRcIDuCXQS7zpzwxL4jNe', 'Perf Manager', 'USER');

INSERT INTO users (id, username, email, password, display_name, system_role)
SELECT
    format('00000000-0000-0000-0000-0000000010%s', lpad(i::text, 2, '0'))::uuid,
    format('perf_user_%s', lpad(i::text, 2, '0')),
    format('perf_user_%s@vaultly.local', lpad(i::text, 2, '0')),
    '$2a$10$CcQMhgNaJ4LG0WNZJ52Bxe/SFkmwFa/UMRcIDuCXQS7zpzwxL4jNe',
    format('Perf User %s', lpad(i::text, 2, '0')),
    'USER'
FROM generate_series(1, 20) AS i;

-- 2. Seed 21 funds:
--    ...0001 = Hot Benchmark Fund (reads + idempotency burst + 25k bulk tx)
--    ...0002 = Contention Fund (PESSIMISTIC_WRITE withdrawal stress test)
--    ...0003 .. 0021 = 19 Background Funds (475k bulk tx so Seq Scan really scans)
INSERT INTO funds (id, name, description, status, currency, created_by, created_at)
VALUES
    ('00000000-0000-0000-0000-000000000001'::uuid, 'Perf Hot Fund',        'Primary benchmark fund',       'ACTIVE', 'VND', '00000000-0000-0000-0000-000000000100'::uuid, now() - interval '120 days'),
    ('00000000-0000-0000-0000-000000000002'::uuid, 'Perf Contention Fund', 'Withdrawal lock stress fund',  'ACTIVE', 'VND', '00000000-0000-0000-0000-000000000100'::uuid, now() - interval '120 days');

INSERT INTO funds (id, name, description, status, currency, created_by, created_at)
SELECT
    format('00000000-0000-0000-0000-%s', lpad(i::text, 12, '0'))::uuid,
    format('Perf BG Fund %s', lpad(i::text, 2, '0')),
    'Background scale fund',
    'ACTIVE',
    'VND',
    '00000000-0000-0000-0000-000000000100'::uuid,
    now() - interval '120 days'
FROM generate_series(3, 21) AS i;

-- 3. Seed fund_members
-- Hot Fund (...0001): owner + manager + 20 investors
INSERT INTO fund_members (id, fund_id, user_id, joined_at)
VALUES
    ('00000000-0000-0000-0001-000000000100'::uuid, '00000000-0000-0000-0000-000000000001'::uuid, '00000000-0000-0000-0000-000000000100'::uuid, now() - interval '120 days'),
    ('00000000-0000-0000-0001-000000000101'::uuid, '00000000-0000-0000-0000-000000000001'::uuid, '00000000-0000-0000-0000-000000000101'::uuid, now() - interval '120 days');

INSERT INTO fund_members (id, fund_id, user_id, joined_at)
SELECT
    format('00000000-0000-0000-0001-0000000010%s', lpad(i::text, 2, '0'))::uuid,
    '00000000-0000-0000-0000-000000000001'::uuid,
    format('00000000-0000-0000-0000-0000000010%s', lpad(i::text, 2, '0'))::uuid,
    now() - interval '119 days'
FROM generate_series(1, 20) AS i;

-- Contention Fund (...0002): owner + 20 investors
INSERT INTO fund_members (id, fund_id, user_id, joined_at)
VALUES
    ('00000000-0000-0000-0002-000000000100'::uuid, '00000000-0000-0000-0000-000000000002'::uuid, '00000000-0000-0000-0000-000000000100'::uuid, now() - interval '120 days');

INSERT INTO fund_members (id, fund_id, user_id, joined_at)
SELECT
    format('00000000-0000-0000-0002-0000000010%s', lpad(i::text, 2, '0'))::uuid,
    '00000000-0000-0000-0000-000000000002'::uuid,
    format('00000000-0000-0000-0000-0000000010%s', lpad(i::text, 2, '0'))::uuid,
    now() - interval '119 days'
FROM generate_series(1, 20) AS i;

-- Background Funds (...0003..0021): owner + perf_user_01..05
INSERT INTO fund_members (id, fund_id, user_id, joined_at)
SELECT
    gen_random_uuid(),
    format('00000000-0000-0000-0000-%s', lpad(f::text, 12, '0'))::uuid,
    '00000000-0000-0000-0000-000000000100'::uuid,
    now() - interval '120 days'
FROM generate_series(3, 21) AS f;

INSERT INTO fund_members (id, fund_id, user_id, joined_at)
SELECT
    gen_random_uuid(),
    format('00000000-0000-0000-0000-%s', lpad(f::text, 12, '0'))::uuid,
    format('00000000-0000-0000-0000-0000000010%s', lpad(u::text, 2, '0'))::uuid,
    now() - interval '119 days'
FROM generate_series(3, 21) AS f
CROSS JOIN generate_series(1, 5) AS u;

-- 4. Seed fund_member_roles
INSERT INTO fund_member_roles (id, fund_member_id, role, granted_at)
SELECT
    gen_random_uuid(),
    fm.id,
    CASE
        WHEN fm.user_id = '00000000-0000-0000-0000-000000000100'::uuid THEN 'FUND_OWNER'
        WHEN fm.user_id = '00000000-0000-0000-0000-000000000101'::uuid THEN 'FUND_MANAGER'
        ELSE 'FUND_INVESTOR'
    END,
    fm.joined_at
FROM fund_members fm;

-- 5. Seed ledger_accounts (4 fund-level per fund + 1 MEMBER_EQUITY per member)
INSERT INTO ledger_accounts (id, fund_id, fund_member_id, account_type)
SELECT
    CASE
        WHEN f.id = '00000000-0000-0000-0000-000000000001'::uuid AND t.account_type = 'CASH'
            THEN '00000000-0000-0000-0002-000000000001'::uuid
        WHEN f.id = '00000000-0000-0000-0000-000000000001'::uuid AND t.account_type = 'EXPENSE'
            THEN '00000000-0000-0000-0002-000000000002'::uuid
        ELSE gen_random_uuid()
    END,
    f.id,
    NULL,
    t.account_type
FROM funds f
CROSS JOIN (VALUES ('CASH'), ('INVESTMENT'), ('EXPENSE'), ('REVENUE')) AS t(account_type);

INSERT INTO ledger_accounts (id, fund_id, fund_member_id, account_type)
SELECT
    CASE
        WHEN fm.id = '00000000-0000-0000-0001-000000001001'::uuid
            THEN '00000000-0000-0000-0003-000000001001'::uuid
        ELSE gen_random_uuid()
    END,
    fm.fund_id,
    fm.id,
    'MEMBER_EQUITY'
FROM fund_members fm;

-- 6. Seed Contention Fund initial deposits: 20 investors x 200,000 = 4,000,000 VND
CREATE TEMP TABLE _contention_tx AS
SELECT
    gen_random_uuid() AS tx_id,
    fm.fund_id,
    fm.user_id,
    fm.id AS member_id,
    200000.0000::numeric(19, 4) AS amount,
    now() - interval '1 day' AS created_at
FROM fund_members fm
WHERE fm.fund_id = '00000000-0000-0000-0000-000000000002'::uuid
  AND fm.user_id <> '00000000-0000-0000-0000-000000000100'::uuid;

INSERT INTO ledger_transaction (id, fund_id, created_by, amount, transaction_status, transaction_type, description, idempotency_key, created_at)
SELECT
    tx_id, fund_id, user_id, amount, 'COMPLETED', 'DEPOSIT', 'Initial contention balance', gen_random_uuid(), created_at
FROM _contention_tx;

INSERT INTO ledger_entry (id, transaction_id, ledger_account_id, entry_type, amount)
SELECT gen_random_uuid(), ct.tx_id, ca.id, 'DEBIT', ct.amount
FROM _contention_tx ct
JOIN ledger_accounts ca ON ca.fund_id = ct.fund_id AND ca.account_type = 'CASH' AND ca.fund_member_id IS NULL
UNION ALL
SELECT gen_random_uuid(), ct.tx_id, ma.id, 'CREDIT', ct.amount
FROM _contention_tx ct
JOIN ledger_accounts ma ON ma.fund_member_id = ct.member_id AND ma.account_type = 'MEMBER_EQUITY';

-- 7. Bulk seed :tx_count transactions (~2 * :tx_count ledger entries) across Hot Fund + 19 BG funds
--    fund_slot = 0 -> Hot Fund (5% of tx = 25,000 tx when tx_count=500,000; 90% DEPOSIT, 10% EXPENSE)
--    fund_slot = 1..19 -> BG Funds 03..21 (95% of tx = 475,000 tx; 100% DEPOSIT)
CREATE TEMP TABLE _seed_tx AS
WITH raw_gen AS (
    SELECT
        g AS seq,
        gen_random_uuid() AS tx_id,
        (g % 20) AS fund_slot,
        CASE
            WHEN (g % 20) = 0 THEN '00000000-0000-0000-0000-000000000001'::uuid
            ELSE format('00000000-0000-0000-0000-%s', lpad(((g % 20) + 2)::text, 12, '0'))::uuid
        END AS fund_id,
        CASE
            WHEN (g % 20) = 0 AND (g % 200) = 0 THEN 'EXPENSE'
            ELSE 'DEPOSIT'
        END AS tx_type,
        CASE
            WHEN (g % 20) = 0 AND (g % 200) = 0 THEN '00000000-0000-0000-0000-000000000101'::uuid
            WHEN (g % 20) = 0 THEN format('00000000-0000-0000-0000-0000000010%s', lpad((((g / 20) % 20) + 1)::text, 2, '0'))::uuid
            ELSE format('00000000-0000-0000-0000-0000000010%s', lpad((((g / 20) % 5) + 1)::text, 2, '0'))::uuid
        END AS user_id,
        CASE
            WHEN (g % 20) = 0 AND (g % 200) = 0 THEN 100.0000::numeric(19, 4)
            ELSE 1000.0000::numeric(19, 4)
        END AS amount,
        now() - ((:tx_count - g)::numeric / GREATEST(:tx_count, 1) * interval '90 days') AS created_at
    FROM generate_series(1, :tx_count) AS g
)
SELECT
    r.tx_id,
    r.fund_id,
    r.user_id,
    fm.id AS member_id,
    r.tx_type,
    r.amount,
    r.created_at
FROM raw_gen r
JOIN fund_members fm ON fm.fund_id = r.fund_id AND fm.user_id = r.user_id;

INSERT INTO ledger_transaction (id, fund_id, created_by, amount, transaction_status, transaction_type, description, idempotency_key, created_at)
SELECT
    tx_id,
    fund_id,
    user_id,
    amount,
    'COMPLETED',
    tx_type,
    CASE WHEN tx_type = 'EXPENSE' THEN 'Seeded fund expense' ELSE 'Seeded member deposit' END,
    gen_random_uuid(),
    created_at
FROM _seed_tx;

-- Insert balanced DEBIT + CREDIT ledger_entry rows for every seeded transaction
INSERT INTO ledger_entry (id, transaction_id, ledger_account_id, entry_type, amount)
-- DEPOSIT -> DEBIT CASH
SELECT gen_random_uuid(), st.tx_id, ca.id, 'DEBIT', st.amount
FROM _seed_tx st
JOIN ledger_accounts ca ON ca.fund_id = st.fund_id AND ca.account_type = 'CASH' AND ca.fund_member_id IS NULL
WHERE st.tx_type = 'DEPOSIT'
UNION ALL
-- DEPOSIT -> CREDIT MEMBER_EQUITY
SELECT gen_random_uuid(), st.tx_id, ma.id, 'CREDIT', st.amount
FROM _seed_tx st
JOIN ledger_accounts ma ON ma.fund_member_id = st.member_id AND ma.account_type = 'MEMBER_EQUITY'
WHERE st.tx_type = 'DEPOSIT'
UNION ALL
-- EXPENSE -> DEBIT EXPENSE
SELECT gen_random_uuid(), st.tx_id, ea.id, 'DEBIT', st.amount
FROM _seed_tx st
JOIN ledger_accounts ea ON ea.fund_id = st.fund_id AND ea.account_type = 'EXPENSE' AND ea.fund_member_id IS NULL
WHERE st.tx_type = 'EXPENSE'
UNION ALL
-- EXPENSE -> CREDIT CASH
SELECT gen_random_uuid(), st.tx_id, ca.id, 'CREDIT', st.amount
FROM _seed_tx st
JOIN ledger_accounts ca ON ca.fund_id = st.fund_id AND ca.account_type = 'CASH' AND ca.fund_member_id IS NULL
WHERE st.tx_type = 'EXPENSE';

DROP TABLE _contention_tx;
DROP TABLE _seed_tx;

VACUUM ANALYZE;

\echo ''
\echo '=== SEED COMPLETE: ROW COUNTS ==='
SELECT 'users' AS table_name, COUNT(*) AS rows FROM users
UNION ALL SELECT 'funds', COUNT(*) FROM funds
UNION ALL SELECT 'fund_members', COUNT(*) FROM fund_members
UNION ALL SELECT 'fund_member_roles', COUNT(*) FROM fund_member_roles
UNION ALL SELECT 'ledger_accounts', COUNT(*) FROM ledger_accounts
UNION ALL SELECT 'ledger_transaction', COUNT(*) FROM ledger_transaction
UNION ALL SELECT 'ledger_entry', COUNT(*) FROM ledger_entry;

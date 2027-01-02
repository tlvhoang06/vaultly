\echo '===================================================================='
\echo 'VAULTLY EXPLAIN (ANALYZE, BUFFERS) BENCHMARK'
\echo 'Hot Fund ID:       00000000-0000-0000-0000-000000000001'
\echo 'Hot Cash Account:  00000000-0000-0000-0002-000000000001'
\echo 'Hot User 01 ID:    00000000-0000-0000-0000-000000001001'
\echo 'Hot Member 01 ID:  00000000-0000-0000-0001-000000001001'
\echo '===================================================================='

\echo ''
\echo '--- 1. calculateAccountBalance (runs inside PESSIMISTIC_WRITE) ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT COALESCE(
    SUM(CASE WHEN e.entry_type = 'DEBIT' THEN e.amount ELSE -e.amount END), 0
)
FROM ledger_entry e
JOIN ledger_transaction t ON t.id = e.transaction_id
WHERE e.ledger_account_id = '00000000-0000-0000-0002-000000000001'::uuid
  AND t.transaction_status = 'COMPLETED';

\echo ''
\echo '--- 2. getTransactions (paginated history sorted by created_at DESC) ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM ledger_transaction
WHERE fund_id = '00000000-0000-0000-0000-000000000001'::uuid
ORDER BY created_at DESC
LIMIT 20 OFFSET 0;

\echo ''
\echo '--- 3. findTransactionsForMember (INVESTOR row-level filter) ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM ledger_transaction
WHERE fund_id = '00000000-0000-0000-0000-000000000001'::uuid
  AND (created_by = '00000000-0000-0000-0000-000000001001'::uuid OR transaction_type = 'EXPENSE')
ORDER BY created_at DESC
LIMIT 20 OFFSET 0;

\echo ''
\echo '--- 4. getTransactionDetail (load entries by transaction_id) ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM ledger_entry
WHERE transaction_id = (
    SELECT id FROM ledger_transaction
    WHERE fund_id = '00000000-0000-0000-0000-000000000001'::uuid
    LIMIT 1
);

\echo ''
\echo '--- 5. getMyFunds (fund_members lookup by user_id) ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM fund_members
WHERE user_id = '00000000-0000-0000-0000-000000001001'::uuid;

\echo ''
\echo '--- 6. findFundAccountForUpdate & findMemberAccountForUpdate ---'
EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM ledger_accounts
WHERE fund_id = '00000000-0000-0000-0000-000000000001'::uuid
  AND account_type = 'CASH';

EXPLAIN (ANALYZE, BUFFERS)
SELECT *
FROM ledger_accounts
WHERE fund_member_id = '00000000-0000-0000-0001-000000001001'::uuid
  AND account_type = 'MEMBER_EQUITY';

\echo ''
\echo '--- Current Indexes on Ledger & Fund Tables ---'
SELECT tablename, indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename IN ('ledger_entry', 'ledger_transaction', 'ledger_accounts', 'fund_members', 'fund_member_roles')
ORDER BY tablename, indexname;

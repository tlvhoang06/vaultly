\echo '===================================================================='
\echo 'VAULTLY POST-LOAD ACCOUNTING INVARIANT VERIFICATION'
\echo '===================================================================='

\echo ''
\echo '--- Check 1: Double-Entry Balance (SUM(DEBIT) = SUM(CREDIT) = tx.amount) ---'
WITH entry_totals AS (
    SELECT
        e.transaction_id,
        SUM(CASE WHEN e.entry_type = 'DEBIT'  THEN e.amount ELSE 0 END) AS total_debit,
        SUM(CASE WHEN e.entry_type = 'CREDIT' THEN e.amount ELSE 0 END) AS total_credit,
        COUNT(*) AS entry_count
    FROM ledger_entry e
    GROUP BY e.transaction_id
)
SELECT
    COUNT(*) AS unbalanced_transactions,
    CASE WHEN COUNT(*) = 0 THEN 'PASS' ELSE 'FAIL' END AS status
FROM ledger_transaction t
LEFT JOIN entry_totals et ON et.transaction_id = t.id
WHERE et.transaction_id IS NULL
   OR et.entry_count < 2
   OR et.total_debit <> et.total_credit
   OR et.total_debit <> t.amount;

\echo ''
\echo '--- Check 2: Zero Negative Balances (CASH and MEMBER_EQUITY >= 0) ---'
WITH account_balances AS (
    SELECT
        a.id,
        a.fund_id,
        a.account_type,
        COALESCE(SUM(
            CASE
                WHEN a.account_type IN ('CASH', 'INVESTMENT', 'EXPENSE') THEN
                    CASE WHEN e.entry_type = 'DEBIT' THEN e.amount ELSE -e.amount END
                ELSE
                    CASE WHEN e.entry_type = 'CREDIT' THEN e.amount ELSE -e.amount END
            END
        ), 0) AS balance
    FROM ledger_accounts a
    LEFT JOIN ledger_entry e ON e.ledger_account_id = a.id
    LEFT JOIN ledger_transaction t ON t.id = e.transaction_id AND t.transaction_status = 'COMPLETED'
    WHERE a.account_type IN ('CASH', 'MEMBER_EQUITY')
    GROUP BY a.id, a.fund_id, a.account_type
)
SELECT
    COUNT(*) AS negative_balance_accounts,
    CASE WHEN COUNT(*) = 0 THEN 'PASS' ELSE 'FAIL' END AS status
FROM account_balances
WHERE balance < 0;

\echo ''
\echo '--- Check 3: Zero Duplicate (fund_id, idempotency_key) ---'
SELECT
    COUNT(*) AS duplicate_idempotency_keys,
    CASE WHEN COUNT(*) = 0 THEN 'PASS' ELSE 'FAIL' END AS status
FROM (
    SELECT fund_id, idempotency_key
    FROM ledger_transaction
    GROUP BY fund_id, idempotency_key
    HAVING COUNT(*) > 1
) dup;

\echo ''
\echo '--- Summary Statistics ---'
SELECT
    (SELECT COUNT(*) FROM ledger_transaction) AS total_transactions,
    (SELECT COUNT(*) FROM ledger_entry)       AS total_ledger_entries,
    (SELECT COUNT(*) FROM ledger_transaction
     WHERE fund_id = '00000000-0000-0000-0000-000000000002'::uuid
       AND transaction_type = 'WITHDRAWAL')   AS contention_withdrawals,
    (SELECT COALESCE(SUM(CASE WHEN e.entry_type = 'DEBIT' THEN e.amount ELSE -e.amount END), 0)
     FROM ledger_entry e
     JOIN ledger_accounts a ON a.id = e.ledger_account_id
     WHERE a.fund_id = '00000000-0000-0000-0000-000000000002'::uuid
       AND a.account_type = 'CASH')           AS contention_fund_cash_remaining;

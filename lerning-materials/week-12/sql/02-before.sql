-- Выполняется после 01-setup.sql, до 03-after.sql.
SELECT version();
SELECT count(*) AS entries, count(DISTINCT account_id) AS accounts
FROM week12_lab.ledger_entry;

SELECT account_id, count(*) AS entries
FROM week12_lab.ledger_entry
GROUP BY account_id
ORDER BY entries DESC, account_id
LIMIT 5;

SELECT pg_size_pretty(pg_relation_size('week12_lab.ledger_entry')) AS table_size,
       pg_size_pretty(pg_indexes_size('week12_lab.ledger_entry')) AS indexes_size;

-- Редкий кошелёк: 150 строк из 300000.
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, operation_id, operation_type, amount, balance_after, created_at
FROM week12_lab.ledger_entry
WHERE account_id = md5('account:2')::uuid
ORDER BY created_at DESC, id DESC
LIMIT 50;

-- Большой кошелёк: 150000 строк, но нужны только первые 50.
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, operation_id, operation_type, amount, balance_after, created_at
FROM week12_lab.ledger_entry
WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
ORDER BY created_at DESC, id DESC
LIMIT 50;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, operation_id, operation_type, amount, balance_after, created_at
FROM week12_lab.ledger_entry
WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
ORDER BY created_at DESC, id DESC
LIMIT 50 OFFSET 100000;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, payload
FROM week12_lab.outbox_event
WHERE published_at IS NULL
ORDER BY created_at, id
LIMIT 100;

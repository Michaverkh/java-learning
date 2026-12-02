-- Выполняется после 02-before.sql. Повторное создание индексов вызовет ошибку.
CREATE INDEX ledger_entry_history_idx
    ON week12_lab.ledger_entry (account_id, created_at DESC, id DESC);

CREATE INDEX outbox_event_pending_idx
    ON week12_lab.outbox_event (created_at, id)
    WHERE published_at IS NULL;

ANALYZE week12_lab.ledger_entry;
ANALYZE week12_lab.outbox_event;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, operation_id, operation_type, amount, balance_after, created_at
FROM week12_lab.ledger_entry
WHERE account_id = md5('account:2')::uuid
ORDER BY created_at DESC, id DESC
LIMIT 50;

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

-- Подготовка границы вне измерения курсорного запроса.
-- OFFSET 99999 выбирает 100000-ю строку, последнюю перед нужной страницей.
-- В приложении эту пару приносит клиент; такой запрос там не нужен.
CREATE TEMP TABLE week12_cursor AS
SELECT created_at, id
FROM week12_lab.ledger_entry
WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
ORDER BY created_at DESC, id DESC
LIMIT 1 OFFSET 99999;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, operation_id, operation_type, amount, balance_after, created_at
FROM week12_lab.ledger_entry
WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
  AND (created_at, id) < (SELECT created_at, id FROM week12_cursor)
ORDER BY created_at DESC, id DESC
LIMIT 50;

-- Проверка равенства страниц на неизменном наборе, включая порядок.
WITH offset_page AS (
    SELECT id, created_at
    FROM week12_lab.ledger_entry
    WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
    ORDER BY created_at DESC, id DESC
    LIMIT 50 OFFSET 100000
), cursor_page AS (
    SELECT id, created_at
    FROM week12_lab.ledger_entry
    WHERE account_id = '00000000-0000-0000-0000-000000000001'::uuid
      AND (created_at, id) < (SELECT created_at, id FROM week12_cursor)
    ORDER BY created_at DESC, id DESC
    LIMIT 50
)
SELECT (SELECT array_agg(id ORDER BY created_at DESC, id DESC) FROM offset_page)
     = (SELECT array_agg(id ORDER BY created_at DESC, id DESC) FROM cursor_page)
       AS same_page;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, payload
FROM week12_lab.outbox_event
WHERE published_at IS NULL
ORDER BY created_at, id
LIMIT 100;

SELECT pg_size_pretty(pg_relation_size('week12_lab.ledger_entry')) AS table_size,
       pg_size_pretty(pg_indexes_size('week12_lab.ledger_entry')) AS indexes_size,
       pg_size_pretty(pg_relation_size('week12_lab.ledger_entry_history_idx')) AS history_index_size,
       pg_size_pretty(pg_relation_size('week12_lab.outbox_event_pending_idx')) AS partial_index_size;

DROP TABLE week12_cursor;

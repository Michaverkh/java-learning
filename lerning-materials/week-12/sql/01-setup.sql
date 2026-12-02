-- Только отдельная учебная база. Существующая схема вызывает ошибку, не удаляется.
BEGIN;
CREATE SCHEMA week12_lab;

-- Минимальная модель для исследования чтения, не полная схема Wallet Service.
CREATE TABLE week12_lab.ledger_entry (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL,
    operation_id uuid NOT NULL,
    operation_type text NOT NULL,
    amount numeric(19, 2) NOT NULL,
    balance_after numeric(19, 2) NOT NULL CHECK (balance_after >= 0),
    created_at timestamptz NOT NULL
);

WITH source AS (
    SELECT n,
           CASE WHEN n <= 150000
                THEN '00000000-0000-0000-0000-000000000001'::uuid
                ELSE md5('account:' || (2 + (n - 150001) % 1000)::text)::uuid
           END AS account_id,
           CASE WHEN n <= 150000 THEN n
                ELSE 1 + (n - 150001) / 1000
           END AS account_sequence
    FROM generate_series(1, 300000) AS series(n)
), operations AS (
    SELECT n, account_id,
           CASE WHEN account_sequence % 10 = 0 THEN 'WITHDRAWAL'
                ELSE 'DEPOSIT' END AS operation_type,
           CASE WHEN account_sequence % 10 = 0 THEN -1.00
                ELSE 10.00 END AS amount,
           -- Каждые пять последовательных операций имеют одинаковое время.
           timestamptz '2026-01-01 00:00:00+00'
               + ((account_sequence - 1) / 5) * interval '1 second' AS created_at
    FROM source
), identified AS (
    SELECT md5('entry:' || n::text)::uuid AS id,
           md5('operation:' || n::text)::uuid AS operation_id,
           account_id, operation_type, amount, created_at
    FROM operations
)
INSERT INTO week12_lab.ledger_entry
    (id, account_id, operation_id, operation_type, amount, balance_after, created_at)
SELECT id, account_id, operation_id, operation_type, amount,
       sum(amount) OVER (
           PARTITION BY account_id ORDER BY created_at, id
           ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW
       ), created_at
FROM identified;

CREATE TABLE week12_lab.outbox_event (
    id uuid PRIMARY KEY,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    published_at timestamptz
);

INSERT INTO week12_lab.outbox_event (id, payload, created_at, published_at)
SELECT md5('event:' || n::text)::uuid,
       jsonb_build_object('eventType', 'MoneyDeposited', 'sequence', n),
       timestamptz '2026-01-01 00:00:00+00' + n * interval '1 second',
       CASE WHEN n % 100 = 0 THEN NULL
            ELSE timestamptz '2026-01-01 00:00:00+00'
                 + n * interval '1 second' + interval '1 minute'
       END
FROM generate_series(1, 100000) AS series(n);
COMMIT;

ANALYZE week12_lab.ledger_entry;
ANALYZE week12_lab.outbox_event;

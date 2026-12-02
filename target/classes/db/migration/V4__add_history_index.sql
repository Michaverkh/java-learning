CREATE INDEX ledger_entry_history_idx
    ON ledger_entry (account_id, created_at DESC, id DESC);
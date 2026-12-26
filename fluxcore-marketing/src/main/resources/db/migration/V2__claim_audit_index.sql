-- Execute on a dedicated migration connection. Fail instead of blocking writers.
SET @previous_lock_wait = @@SESSION.lock_wait_timeout;
SET SESSION lock_wait_timeout = 5;
ALTER TABLE claim ADD INDEX ix_claim_audit (state, accepted_at, id),
    ALGORITHM=INPLACE, LOCK=NONE;
SET SESSION lock_wait_timeout = @previous_lock_wait;

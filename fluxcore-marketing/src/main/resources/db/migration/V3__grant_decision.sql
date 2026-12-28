CREATE TABLE marketing_grant_decision (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    staff_id BIGINT NOT NULL,
    request_id CHAR(36) NOT NULL,
    event_id CHAR(36) NOT NULL,
    revision CHAR(64) NOT NULL,
    reason_code VARCHAR(32) NOT NULL,
    decision VARCHAR(12) NOT NULL,
    block_reason VARCHAR(48),
    accepted_event_id CHAR(36) GENERATED ALWAYS AS
        (CASE WHEN decision='ACCEPTED' THEN event_id END) STORED,
    old_status VARCHAR(12) NOT NULL,
    old_attempts INT NOT NULL,
    old_error VARCHAR(64),
    trace_id VARCHAR(64) NOT NULL,
    decided_at DATETIME(6) NOT NULL,
    CHECK ((decision='ACCEPTED' AND block_reason IS NULL)
        OR (decision='REJECTED' AND block_reason IS NOT NULL)),
    UNIQUE KEY uk_request(staff_id,request_id),
    UNIQUE KEY uk_accepted(accepted_event_id),
    INDEX ix_history(event_id,decided_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

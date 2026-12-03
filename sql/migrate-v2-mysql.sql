-- Optional ONE-TIME migration for a separate backup-restored legacy database.
-- Never apply this to the existing production namespace as part of xxhf-test installation.
-- For a NEW database use schema-mysql.sql instead. Take a backup before migration.
ALTER TABLE exam ADD COLUMN anti_cheat_enabled TINYINT NOT NULL DEFAULT 0,
    ADD COLUMN max_switch_count INT NOT NULL DEFAULT 3,
    ADD COLUMN switch_grace_seconds INT NOT NULL DEFAULT 2;
ALTER TABLE exam_record ADD COLUMN deadline DATETIME,
    ADD COLUMN last_heartbeat_at DATETIME,
    ADD COLUMN switch_count INT NOT NULL DEFAULT 0,
    ADD KEY idx_record_due(record_status, deadline);
UPDATE exam_record r JOIN exam e ON e.id=r.exam_id
    SET r.deadline=LEAST(DATE_ADD(r.start_time, INTERVAL e.duration_minutes MINUTE), e.end_time)
    WHERE r.deadline IS NULL AND r.start_time IS NOT NULL;
ALTER TABLE exam_answer ADD COLUMN options_snapshot TEXT, ADD COLUMN analysis_snapshot TEXT;
CREATE TABLE IF NOT EXISTS exam_event (
    id BIGINT PRIMARY KEY AUTO_INCREMENT, record_id BIGINT NOT NULL,
    event_id VARCHAR(64) NOT NULL, event_type VARCHAR(30) NOT NULL,
    hidden_seconds INT, counted TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_record_event(record_id,event_id)
);
CREATE TABLE IF NOT EXISTS revoked_token (
    token_hash CHAR(64) PRIMARY KEY, expires_at DATETIME NOT NULL,
    KEY idx_revoked_expiry(expires_at)
);

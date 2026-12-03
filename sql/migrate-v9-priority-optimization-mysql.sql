-- v9: additive and idempotent. Back up first; no legacy row updates.
CREATE TABLE IF NOT EXISTS auth_rate_bucket (
  bucket_key VARCHAR(80) PRIMARY KEY,
  attempts INT NOT NULL DEFAULT 0,
  window_start DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS exam_archive (
  exam_id BIGINT PRIMARY KEY,
  previous_status VARCHAR(20) NOT NULL,
  archived_by BIGINT NOT NULL,
  archived_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Millisecond event time and pending-event index; existing counts, answers and grades remain unchanged. Repeatable.
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='exam_event' AND index_name='idx_event_pending')=0, 'CREATE INDEX idx_event_pending ON exam_event(event_type,counted,created_at)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT datetime_precision FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_event' AND column_name='created_at')<3, 'ALTER TABLE exam_event MODIFY COLUMN created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

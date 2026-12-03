-- Additive workflow schema; run taxonomy backfill in xxhf_test_workflow_upgrade.py after backup.
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='question' AND column_name='source_type')=0,'ALTER TABLE question ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT ''BANK''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='question' AND column_name='primary_knowledge_point_id')=0,'ALTER TABLE question ADD COLUMN primary_knowledge_point_id BIGINT','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_paper' AND column_name='paper_type')=0,'ALTER TABLE exam_paper ADD COLUMN paper_type VARCHAR(20) NOT NULL DEFAULT ''FIXED''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_paper' AND column_name='origin')=0,'ALTER TABLE exam_paper ADD COLUMN origin VARCHAR(30) NOT NULL DEFAULT ''BANK_MANUAL''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_paper' AND column_name='generation_rule')=0,'ALTER TABLE exam_paper ADD COLUMN generation_rule TEXT','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
UPDATE exam SET max_switch_count=1,switch_grace_seconds=0 WHERE anti_cheat_enabled=1 AND status IN ('DRAFT','PUBLISHED');

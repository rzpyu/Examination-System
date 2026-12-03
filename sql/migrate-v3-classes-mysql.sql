-- xxhf-test v3 按班级分配与答卷身份快照。可重复执行；请先备份数据库。
-- 不修改旧考试的个人分配，不扩大旧考试范围。


CREATE TABLE IF NOT EXISTS school_class (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    class_name VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_school_class_name (class_name)
);

CREATE TABLE IF NOT EXISTS exam_class (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    exam_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    UNIQUE KEY uk_exam_class (exam_id, class_id),
    KEY idx_exam_class_class (class_id)
);

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='student' AND column_name='class_id')=0, 'ALTER TABLE student ADD COLUMN class_id BIGINT', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_record' AND column_name='student_name')=0, 'ALTER TABLE exam_record ADD COLUMN student_name VARCHAR(50)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_record' AND column_name='student_no')=0, 'ALTER TABLE exam_record ADD COLUMN student_no VARCHAR(50)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_record' AND column_name='student_phone')=0, 'ALTER TABLE exam_record ADD COLUMN student_phone VARCHAR(30)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='exam_record' AND column_name='student_class_name')=0, 'ALTER TABLE exam_record ADD COLUMN student_class_name VARCHAR(100)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='student' AND index_name='idx_student_class')=0, 'CREATE INDEX idx_student_class ON student(class_id)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO school_class(class_name,status)
SELECT DISTINCT COALESCE(NULLIF(TRIM(class_name),''),'未分班') AS class_name,1 FROM student;
UPDATE student s JOIN school_class c ON c.class_name=COALESCE(NULLIF(TRIM(s.class_name),''),'未分班')
SET s.class_id=c.id,s.class_name=c.class_name WHERE s.class_id IS NULL;
-- 历史身份仅能从现存档案回填；缺失手机号保留为空，不编造数据。
UPDATE exam_record r JOIN student s ON s.id=r.student_id
SET r.student_name=COALESCE(r.student_name,s.name),r.student_no=COALESCE(r.student_no,s.student_no),
    r.student_phone=COALESCE(r.student_phone,s.phone,''),r.student_class_name=COALESCE(r.student_class_name,s.class_name,'');

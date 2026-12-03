-- MySQL 8.4 建库建表（考试平台）

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    password VARCHAR(255) NOT NULL,
    real_name VARCHAR(50) NOT NULL,
    role VARCHAR(20) NOT NULL,
    status TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_sys_user_username (username)
);

CREATE TABLE IF NOT EXISTS school_class (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    class_name VARCHAR(100) NOT NULL,
    managed_by BIGINT,
    status TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_school_class_name (class_name)
);

CREATE TABLE IF NOT EXISTS student (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    student_no VARCHAR(50) NOT NULL,
    name VARCHAR(50) NOT NULL,
    department VARCHAR(100),
    class_name VARCHAR(100),
    class_id BIGINT,
    phone VARCHAR(30),
    email VARCHAR(100),
    status TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_student_no (student_no),
    KEY idx_student_user_id (user_id),
    KEY idx_student_department (department),
    KEY idx_student_class (class_id),
    CONSTRAINT fk_student_user_id FOREIGN KEY (user_id) REFERENCES sys_user(id),
    CONSTRAINT fk_student_class_id FOREIGN KEY (class_id) REFERENCES school_class(id)
);

CREATE TABLE IF NOT EXISTS knowledge_point (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    parent_id BIGINT NOT NULL DEFAULT 0,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(50),
    sort_no INT DEFAULT 0,
    status TINYINT DEFAULT 1,
    created_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_kp_parent (parent_id),
    CONSTRAINT fk_knowledge_point_created_by FOREIGN KEY (created_by) REFERENCES sys_user(id)
);

CREATE TABLE IF NOT EXISTS question_category (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    category_name VARCHAR(100) NOT NULL,
    parent_id BIGINT DEFAULT 0,
    sort_no INT DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS question (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    category_id BIGINT NOT NULL,
    source_type VARCHAR(20) NOT NULL DEFAULT 'BANK',
    primary_knowledge_point_id BIGINT,
    question_type VARCHAR(20) NOT NULL,
    command_rule TEXT,
    content_image_ids TEXT,
    analysis_image_ids TEXT,
    content TEXT NOT NULL,
    correct_answer TEXT,
    analysis TEXT,
    difficulty TINYINT DEFAULT 1,
    default_score DECIMAL(6,2) DEFAULT 1.00,
    visibility VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',
    status TINYINT DEFAULT 1,
    created_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_question_category (category_id),
    KEY idx_question_type (question_type),
    CONSTRAINT fk_question_created_by FOREIGN KEY (created_by) REFERENCES sys_user(id)
);

CREATE TABLE IF NOT EXISTS question_option (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    question_id BIGINT NOT NULL,
    option_key VARCHAR(10) NOT NULL,
    image_ids TEXT,
    option_content TEXT NOT NULL,
    is_correct TINYINT NOT NULL DEFAULT 0,
    sort_no INT DEFAULT 0,
    KEY idx_option_question_id (question_id)
);

CREATE TABLE IF NOT EXISTS question_knowledge (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    question_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NOT NULL,
    weight DECIMAL(4,2) NOT NULL DEFAULT 1.00,
    UNIQUE KEY uk_question_kp (question_id, knowledge_point_id),
    KEY idx_qk_kp (knowledge_point_id)
);

CREATE TABLE IF NOT EXISTS exam_paper (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    paper_name VARCHAR(200) NOT NULL,
    paper_type VARCHAR(20) NOT NULL DEFAULT 'FIXED',
    origin VARCHAR(30) NOT NULL DEFAULT 'BANK_MANUAL',
    generation_rule TEXT,
    total_score DECIMAL(8,2) NOT NULL,
    pass_score DECIMAL(8,2) NOT NULL,
    question_count INT NOT NULL,
    status TINYINT DEFAULT 1,
    created_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_exam_paper_created_by FOREIGN KEY (created_by) REFERENCES sys_user(id)
);

CREATE TABLE IF NOT EXISTS exam_paper_question (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    paper_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    question_score DECIMAL(6,2) NOT NULL,
    sort_no INT NOT NULL,
    UNIQUE KEY uk_paper_question (paper_id, question_id),
    KEY idx_paper_id (paper_id)
);

CREATE TABLE IF NOT EXISTS exam (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    exam_name VARCHAR(200) NOT NULL,
    paper_id BIGINT NOT NULL,
    start_time DATETIME NOT NULL,
    end_time DATETIME NOT NULL,
    stopped_at DATETIME,
    duration_minutes INT NOT NULL,
    allow_submit_minutes INT DEFAULT 0,
    result_visible TINYINT DEFAULT 1,
    answer_visible TINYINT DEFAULT 0,
    anti_cheat_enabled TINYINT NOT NULL DEFAULT 1,
    max_switch_count INT NOT NULL DEFAULT 1,
    switch_grace_seconds INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_exam_time (start_time, end_time),
    CONSTRAINT fk_exam_created_by FOREIGN KEY (created_by) REFERENCES sys_user(id)
);

CREATE TABLE IF NOT EXISTS exam_class (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    exam_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    UNIQUE KEY uk_exam_class (exam_id, class_id),
    KEY idx_exam_class_class (class_id),
    CONSTRAINT fk_exam_class_class_id FOREIGN KEY (class_id) REFERENCES school_class(id)
);

CREATE TABLE IF NOT EXISTS exam_student (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    exam_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    exam_status VARCHAR(20) DEFAULT 'NOT_STARTED',
    UNIQUE KEY uk_exam_student (exam_id, student_id),
    CONSTRAINT fk_exam_student_student_id FOREIGN KEY (student_id) REFERENCES student(id)
);

CREATE TABLE IF NOT EXISTS exam_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    exam_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    student_name VARCHAR(50),
    student_no VARCHAR(50),
    student_phone VARCHAR(30),
    student_class_name VARCHAR(100),
    start_time DATETIME,
    submit_time DATETIME,
    deadline DATETIME,
    last_heartbeat_at DATETIME,
    switch_count INT NOT NULL DEFAULT 0,
    objective_score DECIMAL(8,2) DEFAULT 0,
    subjective_score DECIMAL(8,2) DEFAULT 0,
    total_score DECIMAL(8,2) DEFAULT 0,
    passed TINYINT DEFAULT 0,
    submit_type VARCHAR(20),
    record_status VARCHAR(20),
    UNIQUE KEY uk_exam_record (exam_id, student_id),
    KEY idx_record_student (student_id),
    KEY idx_record_due (record_status, deadline),
    KEY idx_record_exam_score (exam_id, total_score),
    CONSTRAINT fk_exam_record_student_id FOREIGN KEY (student_id) REFERENCES student(id)
);

CREATE TABLE IF NOT EXISTS exam_answer (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    student_answer TEXT,
    correct_answer_snapshot TEXT,
    question_content_snapshot TEXT,
    question_type_snapshot VARCHAR(20),
  manual_review_required TINYINT NULL DEFAULT NULL,
    command_rule_snapshot TEXT,
    content_image_ids_snapshot TEXT,
    analysis_image_ids_snapshot TEXT,
    options_snapshot TEXT,
    analysis_snapshot TEXT,
    question_score DECIMAL(6,2) DEFAULT 0,
    score DECIMAL(6,2) DEFAULT 0,
    is_correct TINYINT,
    flagged TINYINT DEFAULT 0,
    comment TEXT,
    marked_by BIGINT,
    marked_at DATETIME,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_record_question (record_id, question_id),
    KEY idx_answer_record (record_id),
    CONSTRAINT fk_exam_answer_marked_by FOREIGN KEY (marked_by) REFERENCES sys_user(id)
);

CREATE TABLE IF NOT EXISTS student_knowledge_stat (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NOT NULL,
    exam_count INT NOT NULL DEFAULT 0,
    question_count INT NOT NULL DEFAULT 0,
    correct_count INT NOT NULL DEFAULT 0,
    got_score DECIMAL(10,2) NOT NULL DEFAULT 0,
    full_score DECIMAL(10,2) NOT NULL DEFAULT 0,
    mastery_rate DECIMAL(5,2) NOT NULL DEFAULT 0,
    last_exam_id BIGINT,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_student_kp (student_id, knowledge_point_id),
    KEY idx_sks_kp_rate (knowledge_point_id, mastery_rate),
    CONSTRAINT fk_student_knowledge_stat_student_id FOREIGN KEY (student_id) REFERENCES student(id)
);

CREATE TABLE IF NOT EXISTS sys_oper_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT,
    username VARCHAR(50),
    client_ip VARCHAR(45),
    operation VARCHAR(100),
    detail TEXT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sys_user_avatar (
    user_id BIGINT PRIMARY KEY,
    content_type VARCHAR(80) NOT NULL DEFAULT 'image/png',
    photo MEDIUMBLOB NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS exam_event (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_id BIGINT NOT NULL,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(30) NOT NULL,
    hidden_seconds INT,
    counted TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_record_event (record_id, event_id),
    KEY idx_event_pending (event_type, counted, created_at)
);

CREATE TABLE IF NOT EXISTS revoked_token (
    token_hash CHAR(64) PRIMARY KEY,
    expires_at DATETIME NOT NULL,
    KEY idx_revoked_expiry (expires_at)
);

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

CREATE TABLE IF NOT EXISTS exam_audience_archive (
    exam_id BIGINT PRIMARY KEY,
    audience_json LONGTEXT NOT NULL,
    archived_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS resource_trash (
    resource_type VARCHAR(20) NOT NULL,
    resource_id BIGINT NOT NULL,
    previous_status VARCHAR(20) NOT NULL,
    deleted_by BIGINT NOT NULL,
    deleted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(resource_type,resource_id)
);
CREATE TABLE IF NOT EXISTS account_retirement (
    user_id BIGINT PRIMARY KEY,
    original_username VARCHAR(50) NOT NULL,
    original_student_no VARCHAR(50),
    removal_type VARCHAR(16) NOT NULL DEFAULT 'RETIRED',
    retired_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    retired_by BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS question_media (
    id VARCHAR(36) PRIMARY KEY,
    created_by BIGINT NOT NULL,
    content_type VARCHAR(30) NOT NULL,
    byte_size INT NOT NULL,
    width INT NOT NULL,
    height INT NOT NULL,
    photo LONGBLOB NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_question_media_owner (created_by)
);

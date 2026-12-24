-- Migration V2: Master Sheet Batches/Records, Eligibility & Policy Columns, ID OCR Fields, Screen Share Sessions & Tab-Switch Audit Metadata
-- Compatible with MySQL 8.0+

ALTER TABLE students
    ADD COLUMN IF NOT EXISTS gender VARCHAR(24) DEFAULT 'Unspecified',
    ADD COLUMN IF NOT EXISTS pwd BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS master_sheet_batch_id BIGINT NULL;

CREATE TABLE IF NOT EXISTS master_sheet_batches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    batch_name VARCHAR(160) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'STAGED',
    total_rows INT NOT NULL DEFAULT 0,
    valid_rows INT NOT NULL DEFAULT 0,
    saved_rows INT NOT NULL DEFAULT 0,
    failed_rows INT NOT NULL DEFAULT 0,
    duplicate_rows INT NOT NULL DEFAULT 0,
    invalid_rows INT NOT NULL DEFAULT 0,
    validation_report_json TEXT NULL,
    uploaded_by_admin_id BIGINT NULL,
    uploaded_by_email VARCHAR(160) NULL,
    activated_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ms_batch_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS master_sheet_records (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    sheet_row_number INT NOT NULL,
    full_name VARCHAR(120) NULL,
    student_code VARCHAR(64) NULL,
    email VARCHAR(160) NULL,
    phone VARCHAR(32) NULL,
    department VARCHAR(100) NULL,
    branch VARCHAR(100) NULL,
    year_of_study INT NULL,
    cgpa DECIMAL(4,2) NULL,
    gender VARCHAR(24) NULL,
    pwd BOOLEAN NOT NULL DEFAULT FALSE,
    extra_attributes_json TEXT NULL,
    validation_status VARCHAR(20) NOT NULL DEFAULT 'VALID',
    validation_message VARCHAR(500) NULL,
    linked_student_id BIGINT NULL,
    CONSTRAINT fk_ms_rec_batch FOREIGN KEY (batch_id) REFERENCES master_sheet_batches(id) ON DELETE CASCADE,
    INDEX idx_ms_record_batch (batch_id),
    INDEX idx_ms_record_email (email),
    INDEX idx_ms_record_code (student_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE examinations
    ADD COLUMN IF NOT EXISTS subject VARCHAR(120) NULL,
    ADD COLUMN IF NOT EXISTS tab_switch_policy VARCHAR(24) NOT NULL DEFAULT 'WARN',
    ADD COLUMN IF NOT EXISTS max_tab_switches INT NOT NULL DEFAULT 3,
    ADD COLUMN IF NOT EXISTS block_on_screen_share_stop BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS release_results_automatically BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS require_safe_exam_browser BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS eligibility_filter_json TEXT NULL;

ALTER TABLE study_materials
    ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(1000) NULL,
    ADD COLUMN IF NOT EXISTS extracted_text TEXT NULL;

ALTER TABLE id_verifications
    ADD COLUMN IF NOT EXISTS examination_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS ai_extracted_name VARCHAR(120) NULL,
    ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(500) NULL;

ALTER TABLE exam_attempts
    ADD COLUMN IF NOT EXISTS tab_switch_count INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS screen_share_interruption_count INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS submission_reason VARCHAR(48) NULL,
    ADD COLUMN IF NOT EXISTS live_face_count INT NULL,
    ADD COLUMN IF NOT EXISTS live_face_status VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS live_phone_detected BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS live_additional_person_detected BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS live_gaze_direction VARCHAR(24) NULL,
    ADD COLUMN IF NOT EXISTS live_head_pose_direction VARCHAR(24) NULL,
    ADD COLUMN IF NOT EXISTS ai_service_status VARCHAR(24) NULL,
    ADD COLUMN IF NOT EXISTS ai_last_analyzed_at DATETIME NULL;

ALTER TABLE user_accounts
    ADD COLUMN IF NOT EXISTS password_setup_required BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS pre_exam_check_states (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    student_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    id_verified BOOLEAN NOT NULL DEFAULT FALSE,
    id_attempts INT NOT NULL DEFAULT 0,
    otp_verified BOOLEAN NOT NULL DEFAULT FALSE,
    otp_verified_at DATETIME NULL,
    camera_verified BOOLEAN NOT NULL DEFAULT FALSE,
    camera_verified_at DATETIME NULL,
    mic_verified BOOLEAN NOT NULL DEFAULT FALSE,
    mic_verified_at DATETIME NULL,
    screen_share_verified BOOLEAN NOT NULL DEFAULT FALSE,
    screen_share_verified_at DATETIME NULL,
    updated_at DATETIME NULL,
    CONSTRAINT uq_pre_exam_student_exam UNIQUE (student_id, examination_id),
    CONSTRAINT fk_pre_exam_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_pre_exam_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE student_answers
    ADD COLUMN IF NOT EXISTS selected_option_ids_csv VARCHAR(255) NULL;

ALTER TABLE violations
    ADD COLUMN IF NOT EXISTS hidden_at DATETIME NULL,
    ADD COLUMN IF NOT EXISTS returned_at DATETIME NULL,
    ADD COLUMN IF NOT EXISTS duration_seconds BIGINT NULL,
    ADD COLUMN IF NOT EXISTS incident_number INT NULL,
    ADD COLUMN IF NOT EXISTS event_source VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS metadata_json TEXT NULL;

CREATE TABLE IF NOT EXISTS screen_share_sessions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_token VARCHAR(64) NOT NULL UNIQUE,
    attempt_id BIGINT NULL,
    student_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'NOT_STARTED',
    display_surface VARCHAR(40) NULL,
    started_at DATETIME NULL,
    last_heartbeat_at DATETIME NULL,
    interrupted_at DATETIME NULL,
    recovered_at DATETIME NULL,
    ended_at DATETIME NULL,
    interruption_count INT NOT NULL DEFAULT 0,
    history_json TEXT NULL,
    CONSTRAINT fk_ss_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE SET NULL,
    CONSTRAINT fk_ss_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_ss_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
    INDEX idx_ss_student_exam (student_id, examination_id),
    INDEX idx_ss_status_hb (status, last_heartbeat_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

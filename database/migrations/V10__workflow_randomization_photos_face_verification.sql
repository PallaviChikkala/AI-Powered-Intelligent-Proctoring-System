-- Migration V10: Persisted question randomization order, Step 5 instructions agreement,
-- multi-document study material metadata, bulk student passport photos, and face identity verification audit logs.

ALTER TABLE exam_attempts
    ADD COLUMN question_order_json TEXT NULL,
    ADD COLUMN face_verified BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN face_verified_at DATETIME(6) NULL,
    ADD COLUMN face_verification_status VARCHAR(32) NULL;

ALTER TABLE pre_exam_check_states
    ADD COLUMN instructions_agreed BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN instructions_agreed_at DATETIME(6) NULL,
    ADD COLUMN face_verified BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN face_verified_at DATETIME(6) NULL,
    ADD COLUMN face_verification_status VARCHAR(32) NULL,
    ADD COLUMN face_verification_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN face_verification_message VARCHAR(500) NULL,
    ADD COLUMN face_verification_reviewed_by_admin_id BIGINT NULL,
    ADD COLUMN face_verification_reviewed_at DATETIME(6) NULL,
    ADD COLUMN face_verification_override_reason VARCHAR(500) NULL;

ALTER TABLE study_materials
    ADD COLUMN documents_metadata_json LONGTEXT NULL;

ALTER TABLE questions
    ADD COLUMN source_document_name VARCHAR(255) NULL;

CREATE TABLE IF NOT EXISTS student_photos (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    student_id BIGINT NOT NULL,
    student_code VARCHAR(64) NOT NULL,
    storage_path VARCHAR(512) NOT NULL,
    original_filename VARCHAR(255) NULL,
    content_type VARCHAR(64) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    sha256_hash VARCHAR(64) NULL,
    uploaded_by_admin_id BIGINT NULL,
    uploaded_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_student_photos_student UNIQUE (student_id),
    CONSTRAINT fk_student_photos_student FOREIGN KEY (student_id) REFERENCES students(id),
    INDEX idx_student_photos_code (student_code)
);

CREATE TABLE IF NOT EXISTS face_verification_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    student_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    attempt_index INT NOT NULL DEFAULT 1,
    outcome VARCHAR(40) NOT NULL,
    similarity_score DOUBLE NULL,
    threshold_used DOUBLE NULL,
    engine_name VARCHAR(64) NULL,
    face_count_detected INT NULL,
    message VARCHAR(500) NULL,
    reviewed_by_admin_id BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    override_reason VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_face_log_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_face_log_exam FOREIGN KEY (examination_id) REFERENCES examinations(id),
    INDEX idx_face_log_student_exam (student_id, examination_id, created_at)
);

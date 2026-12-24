-- Migration V5: Async Master Sheet Jobs, Idempotency Keys, Progress Tracking & Performance Indexes
-- Preserves all historical exam data; adds NO cascade deletes.

ALTER TABLE master_sheet_batches
    ADD COLUMN job_id VARCHAR(64) NULL,
    ADD COLUMN idempotency_key VARCHAR(128) NULL,
    ADD COLUMN file_sha256 VARCHAR(64) NULL,
    ADD COLUMN processing_stage VARCHAR(64) NULL,
    ADD COLUMN processed_rows INT NOT NULL DEFAULT 0,
    ADD COLUMN progress_percent INT NOT NULL DEFAULT 0,
    ADD COLUMN error_message VARCHAR(1000) NULL,
    ADD COLUMN updated_at DATETIME(6) NULL,
    ADD UNIQUE INDEX uq_ms_batch_job_id (job_id),
    ADD UNIQUE INDEX uq_ms_batch_idempotency_key (idempotency_key),
    ADD INDEX idx_ms_batch_file_sha256 (file_sha256),
    ADD INDEX idx_ms_batch_status_activated (status, activated_at);

CREATE INDEX idx_students_ms_batch ON students (master_sheet_batch_id);
CREATE INDEX idx_id_verif_student_submitted ON id_verifications (student_id, submitted_at);

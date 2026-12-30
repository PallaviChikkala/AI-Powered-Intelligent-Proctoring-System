-- Migration V14: Add dedicated College Email & Personal Email columns plus scalability indexes.
-- Safe and idempotent for MySQL 8.0+ (can be executed multiple times safely).

SET @db := DATABASE();

-- 1. students.college_email
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'students' AND COLUMN_NAME = 'college_email'
);
SET @sql := IF(@col_exists = 0,
  'ALTER TABLE students ADD COLUMN college_email VARCHAR(160) NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. students.personal_email
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'students' AND COLUMN_NAME = 'personal_email'
);
SET @sql := IF(@col_exists = 0,
  'ALTER TABLE students ADD COLUMN personal_email VARCHAR(160) NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. master_sheet_records.college_email
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'master_sheet_records' AND COLUMN_NAME = 'college_email'
);
SET @sql := IF(@col_exists = 0,
  'ALTER TABLE master_sheet_records ADD COLUMN college_email VARCHAR(160) NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. master_sheet_records.personal_email
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'master_sheet_records' AND COLUMN_NAME = 'personal_email'
);
SET @sql := IF(@col_exists = 0,
  'ALTER TABLE master_sheet_records ADD COLUMN personal_email VARCHAR(160) NULL',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. Scalability index: idx_ms_batch_email_code on master_sheet_records
SET @idx_exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'master_sheet_records' AND INDEX_NAME = 'idx_ms_batch_email_code'
);
SET @sql := IF(@idx_exists = 0,
  'CREATE INDEX idx_ms_batch_email_code ON master_sheet_records (batch_id, email, student_code)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. Scalability index: idx_viol_archived_occurred on violations
SET @idx_exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'violations' AND INDEX_NAME = 'idx_viol_archived_occurred'
);
SET @sql := IF(@idx_exists = 0,
  'CREATE INDEX idx_viol_archived_occurred ON violations (archived_from_queue, occurred_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

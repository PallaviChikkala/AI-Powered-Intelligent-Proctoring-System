-- Migration V12: Bind face identity verification state to the exact enrolled reference photograph
-- (photo ID + SHA-256 hash) so replacing a photo or switching accounts never reuses stale verification.

SET @db := DATABASE();

SET @sql := (
    SELECT IF(
        EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = @db AND table_name = 'pre_exam_check_states' AND column_name = 'face_verified_photo_id'),
        'SELECT 1',
        'ALTER TABLE pre_exam_check_states ADD COLUMN face_verified_photo_id BIGINT NULL'
    )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(
        EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema = @db AND table_name = 'pre_exam_check_states' AND column_name = 'face_verified_photo_hash'),
        'SELECT 1',
        'ALTER TABLE pre_exam_check_states ADD COLUMN face_verified_photo_hash VARCHAR(64) NULL'
    )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

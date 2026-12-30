
-- Ensure require_safe_exam_browser exists and defaults to FALSE.
SET @db := DATABASE();

SET @column_exists := (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = @db
      AND table_name = 'examinations'
      AND column_name = 'require_safe_exam_browser'
);

SET @sql := IF(
    @column_exists = 0,
    'ALTER TABLE examinations ADD COLUMN require_safe_exam_browser TINYINT(1) NOT NULL DEFAULT 0',
    'ALTER TABLE examinations MODIFY COLUMN require_safe_exam_browser TINYINT(1) NOT NULL DEFAULT 0'
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

USE university_proctoring;

SHOW COLUMNS FROM examinations
LIKE 'require_safe_exam_browser';
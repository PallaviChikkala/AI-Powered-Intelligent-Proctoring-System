-- Migration V7: Add optional per-question image metadata columns to questions table
-- Preserves all existing questions, exam_questions links, and student_answers relationships.

ALTER TABLE questions
    ADD COLUMN image_url VARCHAR(512) NULL,
    ADD COLUMN image_original_name VARCHAR(255) NULL,
    ADD COLUMN image_storage_provider VARCHAR(40) NULL DEFAULT 'LOCAL';

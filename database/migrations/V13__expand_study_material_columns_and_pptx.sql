-- Migration V13: Support multi-document PPTX/PDF/DOCX/TXT uploads without truncation errors.
-- Widens extracted_text from TEXT (64KB) to LONGTEXT, original_filename to VARCHAR(512),
-- and adds PPTX to study_materials.source_type enum.

ALTER TABLE study_materials
    MODIFY COLUMN extracted_text LONGTEXT NULL,
    MODIFY COLUMN original_filename VARCHAR(512) NULL,
    MODIFY COLUMN source_type ENUM('DOCX','GOOGLE_DRIVE','MULTI_DOCUMENT','PDF','PDF_QUESTION_PAPER','PPTX','TXT') NOT NULL;

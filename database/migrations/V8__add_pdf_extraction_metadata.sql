-- Migration V8: Add PDF exact question extraction metadata and enum values
ALTER TABLE questions
    MODIFY COLUMN source_type ENUM('AI_GENERATED','MANUAL','PDF_EXTRACTED') NOT NULL,
    ADD COLUMN source_question_number VARCHAR(32) NULL,
    ADD COLUMN source_page_numbers VARCHAR(120) NULL,
    ADD COLUMN extraction_confidence DOUBLE NULL,
    ADD COLUMN extraction_status VARCHAR(32) NULL,
    ADD COLUMN extraction_notes VARCHAR(1000) NULL,
    ADD COLUMN additional_images_json TEXT NULL;

ALTER TABLE study_materials
    MODIFY COLUMN source_type ENUM('DOCX','GOOGLE_DRIVE','MULTI_DOCUMENT','PDF','PDF_QUESTION_PAPER','TXT') NOT NULL;

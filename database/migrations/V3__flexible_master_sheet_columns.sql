-- Migration V3: Flexible Dynamic Master Sheet Schema
-- Compatible with MySQL 8.0+
-- Adds typed columns for the 11-column Master Sheet format plus extensible extra_attributes_json,
-- widens student_code to VARCHAR(64), and allows optional academic columns to be NULL.

ALTER TABLE students
    MODIFY COLUMN student_code VARCHAR(64) NOT NULL,
    MODIFY COLUMN department VARCHAR(100) NULL,
    MODIFY COLUMN branch VARCHAR(100) NULL,
    MODIFY COLUMN year_of_study INT NULL,
    ADD COLUMN serial_number VARCHAR(32) NULL,
    ADD COLUMN active_backlogs INT NULL,
    ADD COLUMN backlogs_history VARCHAR(255) NULL,
    ADD COLUMN graduation_batch VARCHAR(64) NULL,
    ADD COLUMN tenth_score VARCHAR(32) NULL,
    ADD COLUMN twelfth_score VARCHAR(32) NULL,
    ADD COLUMN extra_attributes_json TEXT NULL;

ALTER TABLE master_sheet_records
    ADD COLUMN serial_number VARCHAR(32) NULL,
    ADD COLUMN active_backlogs INT NULL,
    ADD COLUMN backlogs_history VARCHAR(255) NULL,
    ADD COLUMN graduation_batch VARCHAR(64) NULL,
    ADD COLUMN tenth_score VARCHAR(32) NULL,
    ADD COLUMN twelfth_score VARCHAR(32) NULL;

ALTER TABLE master_sheet_batches
    ADD COLUMN column_mapping_json TEXT NULL;

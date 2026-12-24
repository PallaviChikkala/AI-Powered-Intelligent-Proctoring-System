-- Migration V4: Widen Master Sheet JSON/text columns from TEXT (64KB) to LONGTEXT
-- Prevents MySQL DataTruncation errors when uploading large multi-hundred-row workbooks
-- with many dynamic/extra columns.

ALTER TABLE master_sheet_batches
    MODIFY COLUMN validation_report_json LONGTEXT NULL,
    MODIFY COLUMN column_mapping_json LONGTEXT NULL;

ALTER TABLE master_sheet_records
    MODIFY COLUMN extra_attributes_json LONGTEXT NULL,
    MODIFY COLUMN validation_message VARCHAR(1000) NULL;

ALTER TABLE students
    MODIFY COLUMN extra_attributes_json LONGTEXT NULL;

-- Migration V6: Widen CGPA column from DECIMAL(4,2) to DECIMAL(5,2)
-- Allows storing percentage-scale entries (e.g. 60, 75.05, 81.7) without truncating or rejecting valid students.

ALTER TABLE students
    MODIFY COLUMN cgpa DECIMAL(5,2) NULL;

ALTER TABLE master_sheet_records
    MODIFY COLUMN cgpa DECIMAL(5,2) NULL;

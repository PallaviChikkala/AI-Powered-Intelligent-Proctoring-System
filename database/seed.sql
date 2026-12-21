-- =============================================================================
-- Sample Institutional Seed Data for University Placement Proctoring System
-- =============================================================================
USE university_proctoring;

INSERT INTO admins (employee_code, full_name, email, designation, department, active)
VALUES
  ('PO-2026-01', 'Dr. Rajeshwar Rao', 'rajeshwar.rao@university.edu', 'Chief Placement Officer', 'Training & Placement Cell', TRUE),
  ('PO-2026-02', 'Prof. Ananya Kulkarni', 'ananya.kulkarni@university.edu', 'Associate Assessment Coordinator', 'Computer Science & Engineering', TRUE)
ON DUPLICATE KEY UPDATE full_name = VALUES(full_name);

INSERT INTO students (student_code, full_name, email, phone, department, branch, year_of_study, cgpa, active)
VALUES
  ('UNI2026CS001', 'Aarav Sharma', 'aarav.sharma@student.university.edu', '+91-9845011223', 'Engineering', 'Computer Science & Engineering', 4, 8.92, TRUE),
  ('UNI2026CS002', 'Diya Nair', 'diya.nair@student.university.edu', '+91-9845022334', 'Engineering', 'Computer Science & Engineering', 4, 9.15, TRUE),
  ('UNI2026EC003', 'Rohan Verma', 'rohan.verma@student.university.edu', '+91-9845033445', 'Engineering', 'Electronics & Communication', 4, 8.34, TRUE),
  ('UNI2026IT004', 'Sneha Iyer', 'sneha.iyer@student.university.edu', '+91-9845044556', 'Engineering', 'Information Technology', 3, 8.67, TRUE),
  ('UNI2026ME005', 'Vikramaditya Joshi', 'vikram.joshi@student.university.edu', '+91-9845055667', 'Engineering', 'Mechanical Engineering', 4, 7.95, TRUE)
ON DUPLICATE KEY UPDATE full_name = VALUES(full_name);

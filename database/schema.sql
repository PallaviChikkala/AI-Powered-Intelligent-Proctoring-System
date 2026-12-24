-- =============================================================================
-- AI-POWERED INTELLIGENT PROCTORING SYSTEM FOR PLACEMENT ASSESSMENTS
-- MySQL 8.0+ Relational Database Schema
-- =============================================================================

CREATE DATABASE IF NOT EXISTS university_proctoring
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE university_proctoring;

-- 1. Students
CREATE TABLE IF NOT EXISTS students (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_code VARCHAR(32) NOT NULL UNIQUE,
  full_name VARCHAR(120) NOT NULL,
  email VARCHAR(160) NOT NULL UNIQUE,
  phone VARCHAR(24),
  department VARCHAR(100) NOT NULL,
  branch VARCHAR(100) NOT NULL,
  year_of_study INT NOT NULL,
  cgpa DECIMAL(4,2),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  profile_photo_url VARCHAR(512),
  role_code VARCHAR(32) NOT NULL DEFAULT 'ROLE_STUDENT',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_students_dept_year (department, year_of_study),
  INDEX idx_students_active (active)
) ENGINE=InnoDB;

-- 2. Admins / Placement Officers
CREATE TABLE IF NOT EXISTS admins (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  employee_code VARCHAR(32) NOT NULL UNIQUE,
  full_name VARCHAR(120) NOT NULL,
  email VARCHAR(160) NOT NULL UNIQUE,
  designation VARCHAR(100) NOT NULL,
  department VARCHAR(100) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  role_code VARCHAR(32) NOT NULL DEFAULT 'ROLE_PLACEMENT_OFFICER',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- 3. Student ID Verifications
CREATE TABLE IF NOT EXISTS id_verifications (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  id_card_image_url VARCHAR(512) NOT NULL,
  storage_provider VARCHAR(40) NOT NULL DEFAULT 'LOCAL',
  capture_method VARCHAR(32) NOT NULL DEFAULT 'UPLOAD',
  status ENUM('PENDING', 'VERIFIED', 'REJECTED') NOT NULL DEFAULT 'PENDING',
  ai_confidence_score DECIMAL(5,2),
  ai_extracted_code VARCHAR(64),
  ai_match_remarks VARCHAR(500),
  reviewer_remarks VARCHAR(500),
  reviewed_by_admin_id BIGINT NULL,
  submitted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  reviewed_at TIMESTAMP NULL,
  CONSTRAINT fk_id_verif_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  CONSTRAINT fk_id_verif_admin FOREIGN KEY (reviewed_by_admin_id) REFERENCES admins(id) ON DELETE SET NULL,
  INDEX idx_id_verif_student_status (student_id, status)
) ENGINE=InnoDB;

-- 4. Examinations
CREATE TABLE IF NOT EXISTS examinations (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  exam_code VARCHAR(40) NOT NULL UNIQUE,
  title VARCHAR(200) NOT NULL,
  description TEXT,
  instructions TEXT,
  department_scope VARCHAR(100) NOT NULL DEFAULT 'ALL',
  duration_minutes INT NOT NULL,
  total_marks INT NOT NULL,
  passing_marks INT NOT NULL DEFAULT 0,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  status ENUM('DRAFT', 'SCHEDULED', 'ACTIVE', 'CLOSED') NOT NULL DEFAULT 'DRAFT',
  require_id_verification BOOLEAN NOT NULL DEFAULT TRUE,
  require_camera BOOLEAN NOT NULL DEFAULT TRUE,
  require_microphone BOOLEAN NOT NULL DEFAULT TRUE,
  require_screen_share BOOLEAN NOT NULL DEFAULT TRUE,
  created_by_admin_id BIGINT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_exam_admin FOREIGN KEY (created_by_admin_id) REFERENCES admins(id) ON DELETE SET NULL,
  INDEX idx_exam_status_time (status, start_time, end_time)
) ENGINE=InnoDB;

-- 5. Questions (Manual & Approved AI-Generated)
CREATE TABLE IF NOT EXISTS questions (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  subject VARCHAR(100) NOT NULL,
  topic VARCHAR(120) NOT NULL,
  difficulty ENUM('EASY', 'MEDIUM', 'HARD') NOT NULL DEFAULT 'MEDIUM',
  question_text TEXT NOT NULL,
  explanation TEXT,
  marks INT NOT NULL DEFAULT 1,
  source_type ENUM('MANUAL', 'AI_GENERATED') NOT NULL DEFAULT 'MANUAL',
  approval_status ENUM('DRAFT', 'APPROVED', 'REJECTED') NOT NULL DEFAULT 'APPROVED',
  ai_job_id BIGINT NULL,
  image_url VARCHAR(512) NULL,
  image_original_name VARCHAR(255) NULL,
  image_storage_provider VARCHAR(40) NULL DEFAULT 'LOCAL',
  created_by_admin_id BIGINT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_question_admin FOREIGN KEY (created_by_admin_id) REFERENCES admins(id) ON DELETE SET NULL,
  INDEX idx_question_filter (subject, topic, difficulty, approval_status)
) ENGINE=InnoDB;

-- 6. Question Options
CREATE TABLE IF NOT EXISTS question_options (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  question_id BIGINT NOT NULL,
  option_label VARCHAR(8) NOT NULL,
  option_text VARCHAR(1000) NOT NULL,
  is_correct BOOLEAN NOT NULL DEFAULT FALSE,
  sort_order INT NOT NULL DEFAULT 0,
  CONSTRAINT fk_option_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
  INDEX idx_option_question (question_id)
) ENGINE=InnoDB;

-- 7. Exam Question Mapping
CREATE TABLE IF NOT EXISTS exam_questions (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  examination_id BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  question_order INT NOT NULL DEFAULT 1,
  marks_override INT NULL,
  CONSTRAINT fk_eq_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
  CONSTRAINT fk_eq_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
  UNIQUE KEY uq_exam_question (examination_id, question_id)
) ENGINE=InnoDB;

-- 8. Exam Assignments (Eligible Students per Examination)
CREATE TABLE IF NOT EXISTS exam_assignments (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  examination_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  eligible BOOLEAN NOT NULL DEFAULT TRUE,
  assigned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_ea_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
  CONSTRAINT fk_ea_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  UNIQUE KEY uq_exam_student_assignment (examination_id, student_id)
) ENGINE=InnoDB;

-- 9. Exam Attempts
CREATE TABLE IF NOT EXISTS exam_attempts (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  examination_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  attempt_number INT NOT NULL DEFAULT 1,
  status ENUM('NOT_STARTED', 'IN_PROGRESS', 'SUBMITTED', 'AUTO_SUBMITTED', 'TERMINATED') NOT NULL DEFAULT 'IN_PROGRESS',
  id_verified BOOLEAN NOT NULL DEFAULT FALSE,
  camera_active BOOLEAN NOT NULL DEFAULT FALSE,
  microphone_active BOOLEAN NOT NULL DEFAULT FALSE,
  screen_share_active BOOLEAN NOT NULL DEFAULT FALSE,
  risk_level ENUM('LOW', 'MEDIUM', 'HIGH') NOT NULL DEFAULT 'LOW',
  violation_count INT NOT NULL DEFAULT 0,
  started_at DATETIME NOT NULL,
  expires_at DATETIME NOT NULL,
  submitted_at DATETIME NULL,
  last_heartbeat_at DATETIME NULL,
  client_browser_info VARCHAR(255),
  CONSTRAINT fk_attempt_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
  CONSTRAINT fk_attempt_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  UNIQUE KEY uq_attempt_exam_student_num (examination_id, student_id, attempt_number),
  INDEX idx_attempt_status (status, expires_at)
) ENGINE=InnoDB;

-- 10. Student Answers
CREATE TABLE IF NOT EXISTS student_answers (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  attempt_id BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  selected_option_id BIGINT NULL,
  marked_for_review BOOLEAN NOT NULL DEFAULT FALSE,
  answered_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_sa_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE CASCADE,
  CONSTRAINT fk_sa_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
  CONSTRAINT fk_sa_option FOREIGN KEY (selected_option_id) REFERENCES question_options(id) ON DELETE SET NULL,
  UNIQUE KEY uq_attempt_question_answer (attempt_id, question_id)
) ENGINE=InnoDB;

-- 11. Exam Results
CREATE TABLE IF NOT EXISTS exam_results (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  attempt_id BIGINT NOT NULL UNIQUE,
  examination_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  total_questions INT NOT NULL,
  answered_questions INT NOT NULL,
  correct_answers INT NOT NULL,
  obtained_marks INT NOT NULL,
  total_marks INT NOT NULL,
  percentage DECIMAL(5,2) NOT NULL,
  passed BOOLEAN NOT NULL DEFAULT FALSE,
  publication_status ENUM('PENDING', 'PUBLISHED') NOT NULL DEFAULT 'PUBLISHED',
  published_at TIMESTAMP NULL,
  evaluated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_result_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE CASCADE,
  CONSTRAINT fk_result_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
  CONSTRAINT fk_result_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  INDEX idx_result_student_exam (student_id, examination_id)
) ENGINE=InnoDB;

-- 12. Violations (Reviewable Alerts, Not Automatic Proof)
CREATE TABLE IF NOT EXISTS violations (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  attempt_id BIGINT NULL,
  student_id BIGINT NOT NULL,
  examination_id BIGINT NOT NULL,
  violation_type ENUM(
    'MULTIPLE_FACES_DETECTED',
    'SUSPICIOUS_HEAD_MOVEMENT',
    'MOBILE_PHONE_DETECTED',
    'CAMERA_DISCONNECTED',
    'MICROPHONE_DISCONNECTED',
    'SCREEN_SHARING_STOPPED',
    'TAB_SWITCHING',
    'FULL_SCREEN_EXIT',
    'OTHER_AI_ALERT'
  ) NOT NULL,
  severity ENUM('LOW', 'MEDIUM', 'HIGH', 'CRITICAL') NOT NULL DEFAULT 'MEDIUM',
  source ENUM('BROWSER_TELEMETRY', 'AI_ENGINE') NOT NULL DEFAULT 'AI_ENGINE',
  description VARCHAR(1000) NOT NULL,
  screenshot_url VARCHAR(512),
  confidence_score DECIMAL(5,2),
  review_status ENUM('PENDING_REVIEW', 'REVIEWED_DISMISSED', 'REVIEWED_CONFIRMED') NOT NULL DEFAULT 'PENDING_REVIEW',
  reviewer_remarks VARCHAR(1000),
  reviewed_by_admin_id BIGINT NULL,
  occurred_at DATETIME NOT NULL,
  reviewed_at DATETIME NULL,
  CONSTRAINT fk_viol_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE SET NULL,
  CONSTRAINT fk_viol_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  CONSTRAINT fk_viol_exam FOREIGN KEY (examination_id) REFERENCES examinations(id) ON DELETE CASCADE,
  CONSTRAINT fk_viol_admin FOREIGN KEY (reviewed_by_admin_id) REFERENCES admins(id) ON DELETE SET NULL,
  INDEX idx_viol_filter (examination_id, student_id, review_status, occurred_at)
) ENGINE=InnoDB;

-- 13. Notifications
CREATE TABLE IF NOT EXISTS notifications (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  recipient_type ENUM('STUDENT', 'ADMIN', 'ALL') NOT NULL DEFAULT 'STUDENT',
  student_id BIGINT NULL,
  admin_id BIGINT NULL,
  title VARCHAR(200) NOT NULL,
  message TEXT NOT NULL,
  category ENUM('EXAM', 'VERIFICATION', 'VIOLATION', 'RESULT', 'SYSTEM') NOT NULL DEFAULT 'SYSTEM',
  is_read BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_notif_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
  CONSTRAINT fk_notif_admin FOREIGN KEY (admin_id) REFERENCES admins(id) ON DELETE CASCADE,
  INDEX idx_notif_recipient (recipient_type, student_id, is_read)
) ENGINE=InnoDB;

-- 14. Study Materials (Uploaded PDF/DOCX/Drive Sources for Assessment & AI Question Generation)
CREATE TABLE IF NOT EXISTS study_materials (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL,
  subject VARCHAR(100) NOT NULL,
  source_type ENUM('PDF', 'DOCX', 'GOOGLE_DRIVE') NOT NULL,
  file_url VARCHAR(512) NOT NULL,
  original_filename VARCHAR(255),
  requested_quantity INT NOT NULL DEFAULT 10,
  target_difficulty ENUM('EASY', 'MEDIUM', 'HARD', 'MIXED') NOT NULL DEFAULT 'MIXED',
  ai_job_status ENUM('QUEUED', 'PROCESSING', 'AWAITING_REVIEW', 'COMPLETED', 'FAILED') NOT NULL DEFAULT 'AWAITING_REVIEW',
  external_job_reference VARCHAR(120),
  uploaded_by_admin_id BIGINT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_sm_admin FOREIGN KEY (uploaded_by_admin_id) REFERENCES admins(id) ON DELETE SET NULL,
  INDEX idx_sm_status (ai_job_status, created_at)
) ENGINE=InnoDB;

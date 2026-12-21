package com.university.proctoring.config;

import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Component
public class DataSeeder implements CommandLineRunner {

    @Value("${app.seed.enabled:true}")
    private boolean seedEnabled;

    private final AdminRepository adminRepository;
    private final StudentRepository studentRepository;
    private final QuestionRepository questionRepository;
    private final ExaminationRepository examinationRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final ExamAssignmentRepository examAssignmentRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExamResultRepository examResultRepository;
    private final ViolationRepository violationRepository;
    private final NotificationRepository notificationRepository;
    private final StudyMaterialRepository studyMaterialRepository;

    public DataSeeder(
            AdminRepository adminRepository,
            StudentRepository studentRepository,
            QuestionRepository questionRepository,
            ExaminationRepository examinationRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAssignmentRepository examAssignmentRepository,
            IdVerificationRepository idVerificationRepository,
            ExamAttemptRepository examAttemptRepository,
            ExamResultRepository examResultRepository,
            ViolationRepository violationRepository,
            NotificationRepository notificationRepository,
            StudyMaterialRepository studyMaterialRepository
    ) {
        this.adminRepository = adminRepository;
        this.studentRepository = studentRepository;
        this.questionRepository = questionRepository;
        this.examinationRepository = examinationRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAssignmentRepository = examAssignmentRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.examResultRepository = examResultRepository;
        this.violationRepository = violationRepository;
        this.notificationRepository = notificationRepository;
        this.studyMaterialRepository = studyMaterialRepository;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (!seedEnabled || studentRepository.count() > 0) {
            return;
        }

        Admin officer = new Admin();
        officer.setEmployeeCode("PO-2026-01");
        officer.setFullName("Dr. Rajeshwar Rao");
        officer.setEmail("rajeshwar.rao@university.edu");
        officer.setDesignation("Chief Placement Officer");
        officer.setDepartment("Training & Placement Cell");
        officer = adminRepository.save(officer);

        Student s1 = createStudent("UNI2026CS001", "Aarav Sharma", "aarav.sharma@student.university.edu", "+91-9845011223", "Engineering", "Computer Science & Engineering", 4, "8.92");
        Student s2 = createStudent("UNI2026CS002", "Diya Nair", "diya.nair@student.university.edu", "+91-9845022334", "Engineering", "Computer Science & Engineering", 4, "9.15");
        Student s3 = createStudent("UNI2026EC003", "Rohan Verma", "rohan.verma@student.university.edu", "+91-9845033445", "Engineering", "Electronics & Communication", 4, "8.34");
        Student s4 = createStudent("UNI2026IT004", "Sneha Iyer", "sneha.iyer@student.university.edu", "+91-9845044556", "Engineering", "Information Technology", 3, "8.67");
        Student s5 = createStudent("UNI2026ME005", "Vikramaditya Joshi", "vikram.joshi@student.university.edu", "+91-9845055667", "Engineering", "Mechanical Engineering", 4, "7.95");

        // Pre-verify Diya Nair so both verified and pending/unverified flows can be tested immediately
        IdVerification v2 = new IdVerification();
        v2.setStudent(s2);
        v2.setIdCardImageUrl("/uploads/sample-id-verified.png");
        v2.setStorageProvider("LOCAL");
        v2.setCaptureMethod("UPLOAD");
        v2.setStatus(VerificationStatus.VERIFIED);
        v2.setAiConfidenceScore(new BigDecimal("96.40"));
        v2.setAiExtractedCode("UNI2026CS002");
        v2.setAiMatchRemarks("University barcode and student code matched.");
        v2.setReviewedBy(officer);
        v2.setReviewedAt(LocalDateTime.now().minusDays(1));
        idVerificationRepository.save(v2);

        Question q1 = createQuestion("Data Structures & Algorithms", "Trees & Graphs", DifficultyLevel.MEDIUM,
                "Which traversal of a Binary Search Tree produces nodes in non-decreasing sorted order?",
                "In-order traversal visits left subtree, root, then right subtree.", 2, QuestionSourceType.MANUAL, ApprovalStatus.APPROVED, officer,
                List.of("Pre-order", "In-order", "Post-order", "Level-order"), 1);

        Question q2 = createQuestion("Operating Systems", "Process Synchronization", DifficultyLevel.MEDIUM,
                "Which condition is NOT one of the four Coffman conditions required for a deadlock to occur?",
                "Preemption prevents deadlock; No Preemption is the Coffman condition.", 2, QuestionSourceType.MANUAL, ApprovalStatus.APPROVED, officer,
                List.of("Mutual Exclusion", "Hold and Wait", "Circular Wait", "Preemptive Scheduling"), 3);

        Question q3 = createQuestion("Database Systems", "Transactions & ACID", DifficultyLevel.EASY,
                "Which isolation property ensures that concurrent transactions produce the same state as if executed serially?",
                "Isolation guarantees serializable equivalence of concurrent transactions.", 2, QuestionSourceType.MANUAL, ApprovalStatus.APPROVED, officer,
                List.of("Atomicity", "Consistency", "Isolation", "Durability"), 2);

        Question q4 = createQuestion("Computer Networks", "TCP/IP Protocol Suite", DifficultyLevel.HARD,
                "During TCP congestion control, what happens to the congestion window (cwnd) immediately after a triple duplicate ACK in TCP Reno?",
                "TCP Reno performs fast recovery by halving cwnd instead of dropping to 1 MSS.", 2, QuestionSourceType.MANUAL, ApprovalStatus.APPROVED, officer,
                List.of("Resets to 1 MSS", "Halved to ssthresh", "Doubled exponentially", "Remains unchanged"), 1);

        Question q5 = createQuestion("Aptitude & Reasoning", "Probability", DifficultyLevel.EASY,
                "A placement panel selects 2 candidates randomly from 4 CSE and 2 ECE students. What is the probability both are from CSE?",
                "C(4,2) / C(6,2) = 6 / 15 = 2/5.", 2, QuestionSourceType.MANUAL, ApprovalStatus.APPROVED, officer,
                List.of("2/5", "3/5", "1/3", "4/15"), 0);

        // Active Placement Examination
        Examination activeExam = new Examination();
        activeExam.setExamCode("PLC-2026-CS01");
        activeExam.setTitle("Campus Placement Aptitude & Core CS Assessment — Phase I");
        activeExam.setDescription("Official university placement screening assessment covering Data Structures, OS, DBMS, Networks, and Quantitative Aptitude.");
        activeExam.setInstructions("1. Keep your face clearly visible in the webcam throughout the session.\n2. Share your entire screen before entering.\n3. Do not switch tabs or exit full-screen mode.\n4. Answers auto-save upon selection.");
        activeExam.setDepartmentScope("ALL");
        activeExam.setDurationMinutes(45);
        activeExam.setTotalMarks(10);
        activeExam.setPassingMarks(6);
        activeExam.setStartTime(LocalDateTime.now().minusHours(1));
        activeExam.setEndTime(LocalDateTime.now().plusHours(6));
        activeExam.setStatus(ExamStatus.ACTIVE);
        activeExam.setCreatedBy(officer);
        activeExam = examinationRepository.save(activeExam);

        List<Question> examQs = List.of(q1, q2, q3, q4, q5);
        for (int i = 0; i < examQs.size(); i++) {
            ExamQuestion eq = new ExamQuestion();
            eq.setExamination(activeExam);
            eq.setQuestion(examQs.get(i));
            eq.setQuestionOrder(i + 1);
            examQuestionRepository.save(eq);
        }
        for (Student st : List.of(s1, s2, s3, s4, s5)) {
            ExamAssignment ea = new ExamAssignment();
            ea.setExamination(activeExam);
            ea.setStudent(st);
            ea.setEligible(true);
            examAssignmentRepository.save(ea);
        }

        // Scheduled Upcoming Examination
        Examination upcomingExam = new Examination();
        upcomingExam.setExamCode("PLC-2026-SYS02");
        upcomingExam.setTitle("Systems Engineering & Problem Solving Technical Round");
        upcomingExam.setDescription("Scheduled technical evaluation for shortlisted final-year engineering students.");
        upcomingExam.setInstructions("Ensure stable broadband connectivity and quiet surroundings.");
        upcomingExam.setDepartmentScope("Engineering");
        upcomingExam.setDurationMinutes(60);
        upcomingExam.setTotalMarks(10);
        upcomingExam.setPassingMarks(5);
        upcomingExam.setStartTime(LocalDateTime.now().plusDays(2));
        upcomingExam.setEndTime(LocalDateTime.now().plusDays(2).plusHours(4));
        upcomingExam.setStatus(ExamStatus.SCHEDULED);
        upcomingExam.setCreatedBy(officer);
        upcomingExam = examinationRepository.save(upcomingExam);

        for (int i = 0; i < 3; i++) {
            ExamQuestion eq = new ExamQuestion();
            eq.setExamination(upcomingExam);
            eq.setQuestion(examQs.get(i));
            eq.setQuestionOrder(i + 1);
            examQuestionRepository.save(eq);
        }

        // Closed Completed Examination with Results & Violations
        Examination closedExam = new Examination();
        closedExam.setExamCode("PLC-2026-MOCK00");
        closedExam.setTitle("Pre-Placement Readiness Diagnostic Mock Test");
        closedExam.setDescription("Baseline technical readiness examination conducted by the Placement Cell.");
        closedExam.setInstructions("Standard institutional assessment rules apply.");
        closedExam.setDepartmentScope("ALL");
        closedExam.setDurationMinutes(30);
        closedExam.setTotalMarks(10);
        closedExam.setPassingMarks(5);
        closedExam.setStartTime(LocalDateTime.now().minusDays(4));
        closedExam.setEndTime(LocalDateTime.now().minusDays(4).plusHours(3));
        closedExam.setStatus(ExamStatus.CLOSED);
        closedExam.setCreatedBy(officer);
        closedExam = examinationRepository.save(closedExam);

        ExamAttempt completedAttempt1 = new ExamAttempt();
        completedAttempt1.setExamination(closedExam);
        completedAttempt1.setStudent(s1);
        completedAttempt1.setAttemptNumber(1);
        completedAttempt1.setStatus(AttemptStatus.SUBMITTED);
        completedAttempt1.setIdVerified(true);
        completedAttempt1.setCameraActive(true);
        completedAttempt1.setMicrophoneActive(true);
        completedAttempt1.setScreenShareActive(true);
        completedAttempt1.setRiskLevel(RiskLevel.LOW);
        completedAttempt1.setViolationCount(1);
        completedAttempt1.setStartedAt(LocalDateTime.now().minusDays(4));
        completedAttempt1.setExpiresAt(LocalDateTime.now().minusDays(4).plusMinutes(30));
        completedAttempt1.setSubmittedAt(LocalDateTime.now().minusDays(4).plusMinutes(24));
        completedAttempt1 = examAttemptRepository.save(completedAttempt1);

        ExamResult res1 = new ExamResult();
        res1.setAttempt(completedAttempt1);
        res1.setExamination(closedExam);
        res1.setStudent(s1);
        res1.setTotalQuestions(5);
        res1.setAnsweredQuestions(5);
        res1.setCorrectAnswers(4);
        res1.setObtainedMarks(8);
        res1.setTotalMarks(10);
        res1.setPercentage(new BigDecimal("80.00"));
        res1.setPassed(true);
        res1.setPublicationStatus(PublicationStatus.PUBLISHED);
        res1.setPublishedAt(LocalDateTime.now().minusDays(3));
        examResultRepository.save(res1);

        ExamAttempt completedAttempt3 = new ExamAttempt();
        completedAttempt3.setExamination(closedExam);
        completedAttempt3.setStudent(s3);
        completedAttempt3.setAttemptNumber(1);
        completedAttempt3.setStatus(AttemptStatus.SUBMITTED);
        completedAttempt3.setIdVerified(true);
        completedAttempt3.setCameraActive(true);
        completedAttempt3.setMicrophoneActive(true);
        completedAttempt3.setScreenShareActive(true);
        completedAttempt3.setRiskLevel(RiskLevel.MEDIUM);
        completedAttempt3.setViolationCount(2);
        completedAttempt3.setStartedAt(LocalDateTime.now().minusDays(4));
        completedAttempt3.setExpiresAt(LocalDateTime.now().minusDays(4).plusMinutes(30));
        completedAttempt3.setSubmittedAt(LocalDateTime.now().minusDays(4).plusMinutes(27));
        completedAttempt3 = examAttemptRepository.save(completedAttempt3);

        ExamResult res3 = new ExamResult();
        res3.setAttempt(completedAttempt3);
        res3.setExamination(closedExam);
        res3.setStudent(s3);
        res3.setTotalQuestions(5);
        res3.setAnsweredQuestions(5);
        res3.setCorrectAnswers(3);
        res3.setObtainedMarks(6);
        res3.setTotalMarks(10);
        res3.setPercentage(new BigDecimal("60.00"));
        res3.setPassed(true);
        res3.setPublicationStatus(PublicationStatus.PUBLISHED);
        res3.setPublishedAt(LocalDateTime.now().minusDays(3));
        examResultRepository.save(res3);

        Violation viol = new Violation();
        viol.setAttempt(completedAttempt1);
        viol.setStudent(s1);
        viol.setExamination(closedExam);
        viol.setViolationType(ViolationType.TAB_SWITCHING);
        viol.setSeverity(ViolationSeverity.MEDIUM);
        viol.setSource(ViolationSource.BROWSER_TELEMETRY);
        viol.setDescription("Browser tab lost focus for 3 seconds during question 4.");
        viol.setReviewStatus(ReviewStatus.PENDING_REVIEW);
        viol.setOccurredAt(LocalDateTime.now().minusDays(4).plusMinutes(14));
        violationRepository.save(viol);

        // Sample AI Question Generator Staging Job
        StudyMaterial sm = new StudyMaterial();
        sm.setTitle("Data Structures & Algorithms Placement Handbook");
        sm.setSubject("Data Structures & Algorithms");
        sm.setSourceType(StudyMaterialSourceType.PDF);
        sm.setFileUrl("https://drive.google.com/file/d/sample-university-dsa-syllabus/view");
        sm.setOriginalFilename("DSA_Placement_Syllabus_2026.pdf");
        sm.setRequestedQuantity(5);
        sm.setTargetDifficulty("MEDIUM");
        sm.setAiJobStatus(AiJobStatus.AWAITING_REVIEW);
        sm.setExternalJobReference("AI-STAGE-2026-01");
        sm.setUploadedBy(officer);
        sm = studyMaterialRepository.save(sm);

        // Draft AI-generated question awaiting officer approval
        createQuestion("Data Structures & Algorithms", "Dynamic Programming", DifficultyLevel.MEDIUM,
                "What is the time complexity of the 0/1 Knapsack problem solved using bottom-up dynamic programming for N items and capacity W?",
                "The DP table has dimensions (N+1) x (W+1), giving O(N*W) pseudo-polynomial complexity.",
                2, QuestionSourceType.AI_GENERATED, ApprovalStatus.DRAFT, officer,
                List.of("O(N log W)", "O(N * W)", "O(2^N)", "O(N + W)"), 1, sm.getId());

        Notification n1 = new Notification();
        n1.setRecipientType(RecipientType.ALL);
        n1.setTitle("Placement Phase I Assessment Window Open");
        n1.setMessage("PLC-2026-CS01 is active. Complete your ID card, camera, microphone, and screen-sharing checks on the Examination Readiness page before entering.");
        n1.setCategory(NotificationCategory.EXAM);
        notificationRepository.save(n1);
    }

    private Student createStudent(String code, String name, String email, String phone, String dept, String branch, int year, String cgpa) {
        Student s = new Student();
        s.setStudentCode(code);
        s.setFullName(name);
        s.setEmail(email);
        s.setPhone(phone);
        s.setDepartment(dept);
        s.setBranch(branch);
        s.setYearOfStudy(year);
        s.setCgpa(new BigDecimal(cgpa));
        s.setActive(true);
        return studentRepository.save(s);
    }

    private Question createQuestion(
            String subject, String topic, DifficultyLevel difficulty, String text, String explanation,
            int marks, QuestionSourceType sourceType, ApprovalStatus approvalStatus, Admin admin,
            List<String> optionTexts, int correctIndex
    ) {
        return createQuestion(subject, topic, difficulty, text, explanation, marks, sourceType, approvalStatus, admin, optionTexts, correctIndex, null);
    }

    private Question createQuestion(
            String subject, String topic, DifficultyLevel difficulty, String text, String explanation,
            int marks, QuestionSourceType sourceType, ApprovalStatus approvalStatus, Admin admin,
            List<String> optionTexts, int correctIndex, Long aiJobId
    ) {
        Question q = new Question();
        q.setSubject(subject);
        q.setTopic(topic);
        q.setDifficulty(difficulty);
        q.setQuestionText(text);
        q.setExplanation(explanation);
        q.setMarks(marks);
        q.setSourceType(sourceType);
        q.setApprovalStatus(approvalStatus);
        q.setAiJobId(aiJobId);
        q.setCreatedBy(admin);

        String[] labels = {"A", "B", "C", "D"};
        for (int i = 0; i < optionTexts.size(); i++) {
            QuestionOption opt = new QuestionOption();
            opt.setQuestion(q);
            opt.setOptionLabel(i < labels.length ? labels[i] : String.valueOf(i + 1));
            opt.setOptionText(optionTexts.get(i));
            opt.setIsCorrect(i == correctIndex);
            opt.setSortOrder(i);
            q.getOptions().add(opt);
        }
        return questionRepository.save(q);
    }
}

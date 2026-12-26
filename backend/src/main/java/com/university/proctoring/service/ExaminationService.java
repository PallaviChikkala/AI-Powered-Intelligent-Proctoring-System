package com.university.proctoring.service;

import com.university.proctoring.dto.ExaminationDto;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class ExaminationService {

    private final ExaminationRepository examinationRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final ExamAssignmentRepository examAssignmentRepository;
    private final QuestionRepository questionRepository;
    private final StudentRepository studentRepository;
    private final MasterSheetBatchRepository masterSheetBatchRepository;
    private final MasterSheetRecordRepository masterSheetRecordRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExamResultRepository examResultRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final ViolationRepository violationRepository;
    private final ScreenShareSessionRepository screenShareSessionRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final PreExamCheckStateRepository preExamCheckStateRepository;
    private final StorageService storageService;
    private final NotificationService notificationService;
    private final StudentService studentService;

    public ExaminationService(
            ExaminationRepository examinationRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAssignmentRepository examAssignmentRepository,
            QuestionRepository questionRepository,
            StudentRepository studentRepository,
            MasterSheetBatchRepository masterSheetBatchRepository,
            MasterSheetRecordRepository masterSheetRecordRepository,
            ExamAttemptRepository examAttemptRepository,
            ExamResultRepository examResultRepository,
            StudentAnswerRepository studentAnswerRepository,
            ViolationRepository violationRepository,
            ScreenShareSessionRepository screenShareSessionRepository,
            IdVerificationRepository idVerificationRepository,
            PreExamCheckStateRepository preExamCheckStateRepository,
            StorageService storageService,
            NotificationService notificationService,
            StudentService studentService
    ) {
        this.examinationRepository = examinationRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAssignmentRepository = examAssignmentRepository;
        this.questionRepository = questionRepository;
        this.studentRepository = studentRepository;
        this.masterSheetBatchRepository = masterSheetBatchRepository;
        this.masterSheetRecordRepository = masterSheetRecordRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.examResultRepository = examResultRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.violationRepository = violationRepository;
        this.screenShareSessionRepository = screenShareSessionRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.preExamCheckStateRepository = preExamCheckStateRepository;
        this.storageService = storageService;
        this.notificationService = notificationService;
        this.studentService = studentService;
    }

    @Transactional
    public List<ExaminationDto.Response> listAll() {
        return examinationRepository.findAllByOrderByStartTimeDesc()
                .stream()
                .map(this::reconcileStatusIfNeeded)
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public ExaminationDto.Response getById(Long id) {
        return toDto(reconcileStatusIfNeeded(findEntity(id)));
    }

    @Transactional
    public ExaminationDto.Response getByIdForStudent(Long id, Long studentId) {
        Examination exam = reconcileStatusIfNeeded(findEntity(id));
        ExaminationDto.Response dto = toDto(exam);
        populateStudentAttemptStatus(dto, exam, studentId);
        return dto;
    }

    @Transactional
    public Examination reconcileStatusIfNeeded(Examination exam) {
        if (exam == null || exam.getStatus() == ExamStatus.DRAFT) {
            return exam;
        }
        LocalDateTime now = LocalDateTime.now();
        ExamStatus status = exam.getStatus();
        if (status == ExamStatus.SCHEDULED || status == ExamStatus.PUBLISHED) {
            if (exam.getEndTime() != null && !now.isBefore(exam.getEndTime())) {
                exam.setStatus(ExamStatus.COMPLETED);
                return examinationRepository.save(exam);
            }
            if (exam.getStartTime() != null && !now.isBefore(exam.getStartTime())) {
                exam.setStatus(ExamStatus.ACTIVE);
                return examinationRepository.save(exam);
            }
        } else if (status == ExamStatus.ACTIVE) {
            if (exam.getEndTime() != null && !now.isBefore(exam.getEndTime())) {
                exam.setStatus(ExamStatus.COMPLETED);
                return examinationRepository.save(exam);
            }
        }
        return exam;
    }

    public Examination findEntity(Long id) {
        return examinationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + id));
    }

    @Transactional(readOnly = true)
    public boolean isStudentEligibleForExam(Examination exam, Student student) {
        if (exam.getStatus() == ExamStatus.DRAFT) {
            return false;
        }
        if (!Boolean.TRUE.equals(student.getActive())) {
            return false;
        }
        if (!hasValidMasterSheetAuthorization(student)) {
            return false;
        }
        long assignmentCount = examAssignmentRepository.countByExaminationId(exam.getId());
        if (assignmentCount > 0) {
            return examAssignmentRepository.findByExaminationIdAndStudentId(exam.getId(), student.getId())
                    .map(a -> Boolean.TRUE.equals(a.getEligible()))
                    .orElse(false);
        }
        return "ALL".equalsIgnoreCase(exam.getDepartmentScope())
                || exam.getDepartmentScope().equalsIgnoreCase(student.getDepartment())
                || exam.getDepartmentScope().equalsIgnoreCase(student.getBranch());
    }

    private boolean hasValidMasterSheetAuthorization(Student student) {
        if (student == null || !Boolean.TRUE.equals(student.getActive())) {
            return false;
        }
        return masterSheetBatchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE)
                .filter(activeBatch -> java.util.Objects.equals(student.getMasterSheetBatchId(), activeBatch.getId()))
                .flatMap(activeBatch -> masterSheetRecordRepository.findValidRecordInBatchByEmailAndCode(
                        activeBatch.getId(),
                        student.getEmail(),
                        student.getStudentCode()
                ))
                .isPresent();
    }

    @Transactional(readOnly = true)
    public void assertStudentEligible(Long examinationId, Long studentId) {
        Examination exam = findEntity(examinationId);
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        if (exam.getStatus() == ExamStatus.DRAFT) {
            throw new ForbiddenException("This examination has not been published yet.");
        }
        if (!Boolean.TRUE.equals(student.getActive()) || !hasValidMasterSheetAuthorization(student)) {
            throw new ForbiddenException("Access denied. Your student record is not authorized in the currently active Master Sheet.");
        }
        if (!isStudentEligibleForExam(exam, student)) {
            throw new ForbiddenException("You are not eligible for this examination (" + exam.getExamCode() + ").");
        }
    }

    @Transactional
    public List<ExaminationDto.Response> listForStudent(Long studentId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        if (!Boolean.TRUE.equals(student.getActive()) || !hasValidMasterSheetAuthorization(student)) {
            return List.of();
        }
        return examinationRepository.findAllByOrderByStartTimeDesc().stream()
                .map(this::reconcileStatusIfNeeded)
                .filter(e -> isStudentEligibleForExam(e, student))
                .map(e -> {
                    ExaminationDto.Response dto = toDto(e);
                    populateStudentAttemptStatus(dto, e, student.getId());
                    return dto;
                })
                .toList();
    }

    private void populateStudentAttemptStatus(ExaminationDto.Response dto, Examination exam, Long studentId) {
        var attemptOpt = examAttemptRepository.findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(exam.getId(), studentId);
        if (attemptOpt.isPresent()) {
            ExamAttempt a = attemptOpt.get();
            dto.setAttemptId(a.getId());
            if (a.getStatus() == com.university.proctoring.entity.enums.AttemptStatus.IN_PROGRESS
                    && a.getExpiresAt() != null && LocalDateTime.now().isAfter(a.getExpiresAt())) {
                dto.setAttemptStatus("EXPIRED");
            } else {
                dto.setAttemptStatus(a.getStatus().name());
            }
            dto.setSubmittedAt(a.getSubmittedAt());
            dto.setSubmissionReason(a.getSubmissionReason());
        } else {
            dto.setAttemptStatus("NOT_STARTED");
        }
    }

    @Transactional(readOnly = true)
    public List<QuestionDto.Response> getQuestionsForExam(Long examId) {
        findEntity(examId);
        List<ExamQuestion> eqs = examQuestionRepository.findByExaminationIdWithQuestions(examId);
        java.util.Map<Long, QuestionDto.Response> ordered = new java.util.LinkedHashMap<>();
        for (ExamQuestion eq : eqs) {
            Question q = eq.getQuestion();
            if (ordered.containsKey(q.getId())) continue;
            QuestionDto.Response dto = new QuestionDto.Response();
            dto.setId(q.getId());
            dto.setSubject(q.getSubject());
            dto.setTopic(q.getTopic());
            dto.setDifficulty(q.getDifficulty());
            dto.setQuestionType(q.getQuestionType());
            dto.setQuestionText(q.getQuestionText());
            dto.setExplanation(q.getExplanation());
            dto.setMarks(eq.getMarksOverride() != null ? eq.getMarksOverride() : q.getMarks());
            dto.setSourceType(q.getSourceType());
            dto.setApprovalStatus(q.getApprovalStatus());
            dto.setCorrectBooleanAnswer(q.getCorrectBooleanAnswer());
            dto.setExpectedAnswer(q.getExpectedAnswer());
            dto.setMarkingRubric(q.getMarkingRubric());
            dto.setKeywords(q.getKeywords());
            dto.setCreatedByAdminId(q.getCreatedBy() != null ? q.getCreatedBy().getId() : null);
            dto.setAiJobId(q.getAiJobId());
            dto.setQuestionOrder(eq.getQuestionOrder());
            dto.setImageUrl(QuestionService.buildPublicImageUrl(q));
            dto.setImageOriginalName(q.getImageOriginalName());
            dto.setAdditionalImageUrls(QuestionService.buildAdditionalImageUrls(q));
            dto.setSourceQuestionNumber(q.getSourceQuestionNumber());
            dto.setSourcePageNumbers(q.getSourcePageNumbers());
            dto.setExtractionConfidence(q.getExtractionConfidence());
            dto.setExtractionStatus(q.getExtractionStatus());
            dto.setExtractionNotes(q.getExtractionNotes());
            dto.setCreatedAt(q.getCreatedAt());
            dto.setOptions(q.getOptions().stream().map(o -> {
                QuestionDto.OptionItem oi = new QuestionDto.OptionItem();
                oi.setId(o.getId());
                oi.setOptionLabel(o.getOptionLabel());
                oi.setOptionText(o.getOptionText());
                oi.setIsCorrect(o.getIsCorrect());
                oi.setSortOrder(o.getSortOrder());
                return oi;
            }).toList());
            ordered.put(q.getId(), dto);
        }
        return new ArrayList<>(ordered.values());
    }

    @Transactional
    public ExaminationDto.Response create(ExaminationDto.CreateOrUpdateRequest req) {
        if (examinationRepository.existsByExamCode(req.getExamCode().trim())) {
            throw new ConflictException("Examination code already exists: " + req.getExamCode());
        }
        validateConfiguration(req);
        Examination exam = new Examination();
        applyRequest(exam, req);
        if (exam.getEligibilityFilterJson() == null || exam.getEligibilityFilterJson().isBlank()) {
            exam.setEligibilityFilterJson("{}");
        }
        Examination saved = examinationRepository.save(exam);
        syncQuestions(saved, req.getQuestionIds());
        // Always derive eligibility automatically from the latest active master sheet using the filter criteria.
        List<Long> autoEligibleIds = studentService.filterEligibleEntitiesFromJson(saved.getEligibilityFilterJson())
                .stream().map(Student::getId).toList();
        syncAssignments(saved, autoEligibleIds);
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response update(Long id, ExaminationDto.CreateOrUpdateRequest req) {
        Examination exam = findEntity(id);
        if (exam.getStatus() != ExamStatus.DRAFT) {
            throw new BadRequestException(
                    "Only DRAFT examinations can be edited. Published/scheduled/ongoing/completed examinations are locked."
            );
        }
        if (!exam.getExamCode().equalsIgnoreCase(req.getExamCode().trim())
                && examinationRepository.existsByExamCode(req.getExamCode().trim())) {
            throw new ConflictException("Examination code already exists: " + req.getExamCode());
        }
        validateConfiguration(req);
        String previousFilterJson = exam.getEligibilityFilterJson();
        ExamStatus previousStatus = exam.getStatus();
        applyRequest(exam, req);
        if (exam.getEligibilityFilterJson() == null || exam.getEligibilityFilterJson().isBlank()) {
            exam.setEligibilityFilterJson(previousFilterJson != null && !previousFilterJson.isBlank() ? previousFilterJson : "{}");
        }
        // Preserve lifecycle state driven by the scheduler instead of allowing manual status overrides.
        exam.setStatus(previousStatus);
        Examination saved = examinationRepository.save(exam);
        if (previousStatus != ExamStatus.DRAFT) {
            saved = reconcileStatusIfNeeded(saved);
        }
        if (req.getQuestionIds() != null) {
            syncQuestions(saved, req.getQuestionIds());
        }
        boolean isDraft = previousStatus == ExamStatus.DRAFT;
        boolean filterChanged = !java.util.Objects.equals(previousFilterJson, saved.getEligibilityFilterJson());
        // Automatically recompute assignments for drafts or when filter criteria are updated;
        // preserve historical eligibility snapshots for already-published/completed exams when unchanged.
        if (isDraft || filterChanged) {
            List<Long> autoEligibleIds = studentService.filterEligibleEntitiesFromJson(saved.getEligibilityFilterJson())
                    .stream().map(Student::getId).toList();
            syncAssignments(saved, autoEligibleIds);
        }
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response publish(Long id) {
        Examination exam = findEntity(id);
        if (exam.getStatus() == ExamStatus.CLOSED || exam.getStatus() == ExamStatus.COMPLETED || exam.getStatus() == ExamStatus.EXPIRED) {
            throw new BadRequestException("Cannot publish an already completed or closed examination.");
        }
        if (exam.getEndTime().isBefore(exam.getStartTime()) || exam.getEndTime().isEqual(exam.getStartTime())) {
            throw new BadRequestException("Examination end time must be after start time.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (!now.isBefore(exam.getEndTime())) {
            throw new BadRequestException("Cannot publish an examination whose deadline has already passed. Please update the schedule.");
        }
        if (exam.getTotalMarks() == null || exam.getTotalMarks() <= 0) {
            throw new BadRequestException("Total marks must be positive before publishing.");
        }
        if (exam.getPassingMarks() != null && exam.getPassingMarks() > exam.getTotalMarks()) {
            throw new BadRequestException("Passing marks cannot exceed total marks.");
        }
        List<ExamQuestion> assignedQuestions = examQuestionRepository.findByExaminationIdWithQuestions(id);
        if (assignedQuestions.isEmpty()) {
            throw new BadRequestException("Assign at least one question before publishing an examination.");
        }
        long unapprovedCount = assignedQuestions.stream()
                .filter(eq -> eq.getQuestion().getApprovalStatus() != com.university.proctoring.entity.enums.ApprovalStatus.APPROVED)
                .count();
        if (unapprovedCount > 0) {
            throw new BadRequestException(
                    unapprovedCount + " assigned question(s) are not yet approved. Approve all questions before publishing."
            );
        }
        for (ExamQuestion eq : assignedQuestions) {
            String validationErr = QuestionService.validateForApproval(eq.getQuestion());
            if (validationErr != null) {
                throw new BadRequestException(
                        "Cannot publish examination because Question #" + eq.getQuestionOrder() + " is invalid: " + validationErr
                );
            }
        }

        // Re-evaluate eligibility strictly against the latest authoritative active master sheet batch at publish time.
        List<Long> latestEligibleIds = studentService.filterEligibleEntitiesFromJson(exam.getEligibilityFilterJson())
                .stream().map(Student::getId).toList();
        syncAssignments(exam, latestEligibleIds);

        List<ExamAssignment> assignments = examAssignmentRepository.findByExaminationId(id).stream()
                .filter(a -> Boolean.TRUE.equals(a.getEligible()))
                .toList();
        if (assignments.isEmpty()) {
            throw new BadRequestException("No students in the currently active Master Sheet match the eligibility filters.");
        }

        // Automatically transition strictly by database schedule timestamps vs server time.
        boolean startedAlready = !now.isBefore(exam.getStartTime());
        exam.setStatus(startedAlready ? ExamStatus.ACTIVE : ExamStatus.SCHEDULED);
        Examination saved = examinationRepository.save(exam);
        for (ExamAssignment assignment : assignments) {
            notificationService.send(
                    RecipientType.STUDENT,
                    assignment.getStudent(),
                    (startedAlready ? "Examination Ongoing: " : "Examination Scheduled: ") + saved.getTitle(),
                    "Examination " + saved.getExamCode()
                            + (startedAlready ? " is now open until " + saved.getEndTime() : " is scheduled from " + saved.getStartTime() + " to " + saved.getEndTime())
                            + ". Duration: " + saved.getDurationMinutes() + " minutes.",
                    NotificationCategory.EXAM
            );
        }
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response activate(Long id) {
        Examination exam = findEntity(id);
        if (exam.getStatus() != ExamStatus.PUBLISHED && exam.getStatus() != ExamStatus.SCHEDULED) {
            throw new BadRequestException("Only PUBLISHED or SCHEDULED examinations can transition to ACTIVE.");
        }
        exam.setStatus(ExamStatus.ACTIVE);
        return toDto(examinationRepository.save(exam));
    }

    @Transactional
    public ExaminationDto.Response close(Long id) {
        Examination exam = findEntity(id);
        if (exam.getStatus() == ExamStatus.DRAFT) {
            throw new BadRequestException("Draft examinations should be deleted rather than closed.");
        }
        exam.setStatus(LocalDateTime.now().isAfter(exam.getEndTime()) ? ExamStatus.EXPIRED : ExamStatus.COMPLETED);
        return toDto(examinationRepository.save(exam));
    }

    @Transactional
    public void deleteDraft(Long id) {
        deleteExamination(id);
    }

    @Transactional
    public java.util.Map<String, Object> deleteExamination(Long id) {
        Examination exam = reconcileStatusIfNeeded(findEntity(id));
        boolean hasActiveAttempts = examAttemptRepository.existsByExaminationIdAndStatus(id, AttemptStatus.IN_PROGRESS);
        if (exam.getStatus() == ExamStatus.ACTIVE || hasActiveAttempts) {
            throw new ConflictException(
                    "Cannot delete examination '" + exam.getTitle() + "' (" + exam.getExamCode()
                            + ") while it is actively in progress."
            );
        }
        int deletedEvidenceFiles = deleteExaminationCascadeInternal(exam);
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("deletedExaminationId", id);
        result.put("examCode", exam.getExamCode());
        result.put("title", exam.getTitle());
        result.put("deletedEvidenceFiles", deletedEvidenceFiles);
        return result;
    }

    @Transactional
    public java.util.Map<String, Object> deleteAllExaminations(String confirmToken) {
        if (!"DELETE_ALL".equals(confirmToken)) {
            throw new BadRequestException("Explicit confirmation token 'DELETE_ALL' is required to delete all examinations.");
        }
        List<Examination> allExams = new ArrayList<>(examinationRepository.findAllByOrderByStartTimeDesc());
        int deletedCount = 0;
        int deletedEvidenceFiles = 0;
        List<String> deletedCodes = new ArrayList<>();
        List<String> skippedActive = new ArrayList<>();

        for (Examination exam : allExams) {
            Examination current = reconcileStatusIfNeeded(exam);
            boolean hasActiveAttempts = examAttemptRepository.existsByExaminationIdAndStatus(current.getId(), AttemptStatus.IN_PROGRESS);
            if (current.getStatus() == ExamStatus.ACTIVE || hasActiveAttempts) {
                skippedActive.add(current.getExamCode() + " — " + current.getTitle());
                continue;
            }
            deletedEvidenceFiles += deleteExaminationCascadeInternal(current);
            deletedCodes.add(current.getExamCode());
            deletedCount++;
        }

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("deletedCount", deletedCount);
        result.put("skippedActiveCount", skippedActive.size());
        result.put("deletedExams", deletedCodes);
        result.put("skippedExams", skippedActive);
        result.put("deletedEvidenceFiles", deletedEvidenceFiles);
        return result;
    }

    private int deleteExaminationCascadeInternal(Examination exam) {
        Long examId = exam.getId();
        List<ExamAttempt> attempts = examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(examId);
        List<Long> attemptIds = attempts.stream().map(ExamAttempt::getId).toList();

        // Collect all evidence files referenced by violations linked to this exam or its attempts
        java.util.Set<String> evidenceUrls = new java.util.LinkedHashSet<>();
        for (Violation v : violationRepository.findByExaminationId(examId)) {
            if (v.getScreenshotUrl() != null && !v.getScreenshotUrl().isBlank()) {
                evidenceUrls.add(v.getScreenshotUrl());
            }
        }
        if (!attemptIds.isEmpty()) {
            for (Violation v : violationRepository.findByAttemptIdIn(attemptIds)) {
                if (v.getScreenshotUrl() != null && !v.getScreenshotUrl().isBlank()) {
                    evidenceUrls.add(v.getScreenshotUrl());
                }
            }
        }

        // Delete dependent rows strictly in FK-safe order; never touch students, master sheets, admins, or questions
        if (!attemptIds.isEmpty()) {
            violationRepository.deleteByAttemptIdIn(attemptIds);
            studentAnswerRepository.deleteByAttemptIdIn(attemptIds);
            examResultRepository.deleteByAttemptIdIn(attemptIds);
            screenShareSessionRepository.deleteByAttemptIdIn(attemptIds);
        }
        violationRepository.deleteByExaminationId(examId);
        examResultRepository.deleteByExaminationId(examId);
        screenShareSessionRepository.deleteByExaminationId(examId);
        examAttemptRepository.deleteByExaminationId(examId);
        idVerificationRepository.deleteByExaminationId(examId);
        preExamCheckStateRepository.deleteByExaminationId(examId);
        examQuestionRepository.deleteByExaminationId(examId);
        examAssignmentRepository.deleteByExaminationId(examId);
        examinationRepository.delete(exam);
        examinationRepository.flush();

        int deletedFiles = 0;
        for (String url : evidenceUrls) {
            if (storageService.deleteLocalFileIfPresent(url)) {
                deletedFiles++;
            }
        }
        return deletedFiles;
    }

    private void validateConfiguration(ExaminationDto.CreateOrUpdateRequest req) {
        if (req.getEndTime().isBefore(req.getStartTime()) || req.getEndTime().isEqual(req.getStartTime())) {
            throw new BadRequestException("Examination end time must be after start time.");
        }
        if (req.getPassingMarks() != null && req.getTotalMarks() != null && req.getPassingMarks() > req.getTotalMarks()) {
            throw new BadRequestException("Passing marks cannot exceed total marks.");
        }
    }

    private void applyRequest(Examination e, ExaminationDto.CreateOrUpdateRequest req) {
        e.setExamCode(req.getExamCode().trim());
        e.setTitle(req.getTitle().trim());
        e.setSubject(req.getSubject() != null && !req.getSubject().isBlank() ? req.getSubject().trim() : null);
        e.setDescription(req.getDescription());
        e.setInstructions(req.getInstructions());
        e.setDepartmentScope(req.getDepartmentScope() != null && !req.getDepartmentScope().isBlank()
                ? req.getDepartmentScope().trim() : "ALL");
        e.setDurationMinutes(req.getDurationMinutes());
        e.setTotalMarks(req.getTotalMarks());
        e.setPassingMarks(req.getPassingMarks() != null ? req.getPassingMarks() : 0);
        e.setStartTime(req.getStartTime());
        e.setEndTime(req.getEndTime());
        if (req.getStatus() != null) e.setStatus(req.getStatus());
        e.setRequireIdVerification(Boolean.TRUE.equals(req.getRequireIdVerification()));
        e.setRequireCamera(Boolean.TRUE.equals(req.getRequireCamera()));
        e.setRequireMicrophone(Boolean.TRUE.equals(req.getRequireMicrophone()));
        e.setRequireScreenShare(Boolean.TRUE.equals(req.getRequireScreenShare()));
        e.setTabSwitchPolicy(req.getTabSwitchPolicy() != null && !req.getTabSwitchPolicy().isBlank()
                ? req.getTabSwitchPolicy().trim().toUpperCase() : "WARN");
        e.setMaxTabSwitches(req.getMaxTabSwitches() != null ? req.getMaxTabSwitches() : 3);
        e.setBlockOnScreenShareStop(req.getBlockOnScreenShareStop() != null ? req.getBlockOnScreenShareStop() : true);
        e.setReleaseResultsAutomatically(Boolean.TRUE.equals(req.getReleaseResultsAutomatically()));
        e.setRequireSafeExamBrowser(Boolean.TRUE.equals(req.getRequireSafeExamBrowser()));
        e.setEligibilityFilterJson(req.getEligibilityFilterJson());
    }

    private void syncQuestions(Examination exam, List<Long> questionIds) {
        if (questionIds == null) return;
        // Preserve requested order while deduplicating IDs so the same question is never inserted twice.
        List<Long> orderedUniqueIds = new ArrayList<>(new java.util.LinkedHashSet<>(
                questionIds.stream().filter(java.util.Objects::nonNull).toList()
        ));
        java.util.Set<Long> desiredIds = new java.util.LinkedHashSet<>(orderedUniqueIds);

        List<ExamQuestion> existing = examQuestionRepository.findByExaminationIdWithQuestions(exam.getId());
        java.util.Map<Long, ExamQuestion> existingByQId = new java.util.HashMap<>();
        List<ExamQuestion> toRemove = new ArrayList<>();
        for (ExamQuestion eq : existing) {
            Long qId = eq.getQuestion().getId();
            if (!desiredIds.contains(qId) || existingByQId.containsKey(qId)) {
                toRemove.add(eq);
            } else {
                existingByQId.put(qId, eq);
            }
        }
        if (!toRemove.isEmpty()) {
            examQuestionRepository.deleteAll(toRemove);
            examQuestionRepository.flush();
        }

        int order = 1;
        for (Long qId : orderedUniqueIds) {
            ExamQuestion existingEq = existingByQId.get(qId);
            if (existingEq != null) {
                if (!java.util.Objects.equals(existingEq.getQuestionOrder(), order)) {
                    existingEq.setQuestionOrder(order);
                    examQuestionRepository.save(existingEq);
                }
            } else {
                Question q = questionRepository.findById(qId)
                        .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + qId));
                ExamQuestion eq = new ExamQuestion();
                eq.setExamination(exam);
                eq.setQuestion(q);
                eq.setQuestionOrder(order);
                examQuestionRepository.save(eq);
            }
            order++;
        }
    }

    private void syncAssignments(Examination exam, List<Long> studentIds) {
        if (studentIds == null) return;
        java.util.Set<Long> desiredIds = new java.util.LinkedHashSet<>(
                studentIds.stream().filter(java.util.Objects::nonNull).toList()
        );

        List<ExamAssignment> existing = examAssignmentRepository.findByExaminationId(exam.getId());
        java.util.Map<Long, ExamAssignment> existingBySId = new java.util.HashMap<>();
        List<ExamAssignment> toRemove = new ArrayList<>();
        for (ExamAssignment ea : existing) {
            Long sId = ea.getStudent().getId();
            if (!desiredIds.contains(sId) || existingBySId.containsKey(sId)) {
                toRemove.add(ea);
            } else {
                existingBySId.put(sId, ea);
            }
        }
        if (!toRemove.isEmpty()) {
            examAssignmentRepository.deleteAll(toRemove);
            examAssignmentRepository.flush();
        }

        for (Long sId : desiredIds) {
            ExamAssignment existingEa = existingBySId.get(sId);
            if (existingEa != null) {
                if (!Boolean.TRUE.equals(existingEa.getEligible())) {
                    existingEa.setEligible(true);
                    examAssignmentRepository.save(existingEa);
                }
            } else {
                Student s = studentRepository.findById(sId)
                        .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + sId));
                ExamAssignment ea = new ExamAssignment();
                ea.setExamination(exam);
                ea.setStudent(s);
                ea.setEligible(true);
                examAssignmentRepository.save(ea);
            }
        }
    }

    public ExaminationDto.Response toDto(Examination e) {
        ExaminationDto.Response dto = new ExaminationDto.Response();
        dto.setId(e.getId());
        dto.setExamCode(e.getExamCode());
        dto.setTitle(e.getTitle());
        dto.setSubject(e.getSubject());
        dto.setDescription(e.getDescription());
        dto.setInstructions(e.getInstructions());
        dto.setDepartmentScope(e.getDepartmentScope());
        dto.setDurationMinutes(e.getDurationMinutes());
        dto.setTotalMarks(e.getTotalMarks());
        dto.setPassingMarks(e.getPassingMarks());
        dto.setStartTime(e.getStartTime());
        dto.setEndTime(e.getEndTime());
        dto.setStatus(e.getStatus());
        dto.setRequireIdVerification(e.getRequireIdVerification());
        dto.setRequireCamera(e.getRequireCamera());
        dto.setRequireMicrophone(e.getRequireMicrophone());
        dto.setRequireScreenShare(e.getRequireScreenShare());
        dto.setTabSwitchPolicy(e.getTabSwitchPolicy());
        dto.setMaxTabSwitches(e.getMaxTabSwitches());
        dto.setBlockOnScreenShareStop(e.getBlockOnScreenShareStop());
        dto.setReleaseResultsAutomatically(e.getReleaseResultsAutomatically());
        dto.setRequireSafeExamBrowser(e.getRequireSafeExamBrowser());
        dto.setEligibilityFilterJson(e.getEligibilityFilterJson());

        List<ExamQuestion> eqs = examQuestionRepository.findByExaminationIdWithQuestions(e.getId());
        List<Long> qIds = new ArrayList<>();
        for (ExamQuestion eq : eqs) {
            qIds.add(eq.getQuestion().getId());
        }
        dto.setQuestionIds(qIds);
        dto.setAssignedQuestionCount(qIds.size());

        List<ExamAssignment> eas = examAssignmentRepository.findByExaminationId(e.getId());
        List<Long> sIds = new ArrayList<>();
        for (ExamAssignment ea : eas) {
            if (Boolean.TRUE.equals(ea.getEligible())) {
                sIds.add(ea.getStudent().getId());
            }
        }
        dto.setEligibleStudentIds(sIds);
        dto.setEligibleStudentCount(sIds.size());
        dto.setServerNow(LocalDateTime.now());
        return dto;
    }
}

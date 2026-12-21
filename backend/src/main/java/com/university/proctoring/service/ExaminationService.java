package com.university.proctoring.service;

import com.university.proctoring.dto.ExaminationDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class ExaminationService {

    private final ExaminationRepository examinationRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final ExamAssignmentRepository examAssignmentRepository;
    private final QuestionRepository questionRepository;
    private final StudentRepository studentRepository;
    private final NotificationService notificationService;

    public ExaminationService(
            ExaminationRepository examinationRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAssignmentRepository examAssignmentRepository,
            QuestionRepository questionRepository,
            StudentRepository studentRepository,
            NotificationService notificationService
    ) {
        this.examinationRepository = examinationRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAssignmentRepository = examAssignmentRepository;
        this.questionRepository = questionRepository;
        this.studentRepository = studentRepository;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public List<ExaminationDto.Response> listAll() {
        return examinationRepository.findAllByOrderByStartTimeDesc()
                .stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public ExaminationDto.Response getById(Long id) {
        return toDto(findEntity(id));
    }

    public Examination findEntity(Long id) {
        return examinationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<ExaminationDto.Response> listForStudent(Long studentId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        List<Examination> all = examinationRepository.findAllByOrderByStartTimeDesc();
        List<Long> assignedIds = examAssignmentRepository.findByStudentIdAndEligibleTrue(studentId)
                .stream().map(a -> a.getExamination().getId()).toList();

        return all.stream()
                .filter(e -> e.getStatus() != ExamStatus.DRAFT)
                .filter(e -> assignedIds.isEmpty()
                        ? ("ALL".equalsIgnoreCase(e.getDepartmentScope())
                           || e.getDepartmentScope().equalsIgnoreCase(student.getDepartment())
                           || e.getDepartmentScope().equalsIgnoreCase(student.getBranch()))
                        : (assignedIds.contains(e.getId()) || "ALL".equalsIgnoreCase(e.getDepartmentScope())))
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public ExaminationDto.Response create(ExaminationDto.CreateOrUpdateRequest req) {
        if (examinationRepository.existsByExamCode(req.getExamCode().trim())) {
            throw new ConflictException("Examination code already exists: " + req.getExamCode());
        }
        validateTimeRange(req);
        Examination exam = new Examination();
        applyRequest(exam, req);
        Examination saved = examinationRepository.save(exam);
        syncQuestions(saved, req.getQuestionIds());
        syncAssignments(saved, req.getEligibleStudentIds());
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response update(Long id, ExaminationDto.CreateOrUpdateRequest req) {
        Examination exam = findEntity(id);
        if (!exam.getExamCode().equalsIgnoreCase(req.getExamCode().trim())
                && examinationRepository.existsByExamCode(req.getExamCode().trim())) {
            throw new ConflictException("Examination code already exists: " + req.getExamCode());
        }
        validateTimeRange(req);
        applyRequest(exam, req);
        Examination saved = examinationRepository.save(exam);
        if (req.getQuestionIds() != null) {
            syncQuestions(saved, req.getQuestionIds());
        }
        if (req.getEligibleStudentIds() != null) {
            syncAssignments(saved, req.getEligibleStudentIds());
        }
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response publish(Long id, boolean activateNow) {
        Examination exam = findEntity(id);
        long qCount = examQuestionRepository.countByExaminationId(id);
        if (qCount == 0) {
            throw new BadRequestException("Assign at least one question before publishing an examination.");
        }
        exam.setStatus(activateNow ? ExamStatus.ACTIVE : ExamStatus.SCHEDULED);
        Examination saved = examinationRepository.save(exam);
        notificationService.send(
                RecipientType.ALL,
                null,
                "Examination Published: " + saved.getTitle(),
                "Examination " + saved.getExamCode() + " is now " + saved.getStatus()
                        + ". Duration: " + saved.getDurationMinutes() + " minutes.",
                NotificationCategory.EXAM
        );
        return toDto(saved);
    }

    @Transactional
    public ExaminationDto.Response close(Long id) {
        Examination exam = findEntity(id);
        exam.setStatus(ExamStatus.CLOSED);
        return toDto(examinationRepository.save(exam));
    }

    @Transactional
    public void deleteDraft(Long id) {
        Examination exam = findEntity(id);
        if (exam.getStatus() != ExamStatus.DRAFT) {
            throw new BadRequestException("Only DRAFT examinations can be deleted. Close published examinations instead.");
        }
        examQuestionRepository.deleteByExaminationId(id);
        examAssignmentRepository.deleteByExaminationId(id);
        examinationRepository.delete(exam);
    }

    private void validateTimeRange(ExaminationDto.CreateOrUpdateRequest req) {
        if (req.getEndTime().isBefore(req.getStartTime()) || req.getEndTime().isEqual(req.getStartTime())) {
            throw new BadRequestException("Examination end time must be after start time.");
        }
    }

    private void applyRequest(Examination e, ExaminationDto.CreateOrUpdateRequest req) {
        e.setExamCode(req.getExamCode().trim());
        e.setTitle(req.getTitle().trim());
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
    }

    private void syncQuestions(Examination exam, List<Long> questionIds) {
        if (questionIds == null) return;
        examQuestionRepository.deleteByExaminationId(exam.getId());
        int order = 1;
        for (Long qId : questionIds) {
            Question q = questionRepository.findById(qId)
                    .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + qId));
            ExamQuestion eq = new ExamQuestion();
            eq.setExamination(exam);
            eq.setQuestion(q);
            eq.setQuestionOrder(order++);
            examQuestionRepository.save(eq);
        }
    }

    private void syncAssignments(Examination exam, List<Long> studentIds) {
        if (studentIds == null) return;
        examAssignmentRepository.deleteByExaminationId(exam.getId());
        for (Long sId : studentIds) {
            Student s = studentRepository.findById(sId)
                    .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + sId));
            ExamAssignment ea = new ExamAssignment();
            ea.setExamination(exam);
            ea.setStudent(s);
            ea.setEligible(true);
            examAssignmentRepository.save(ea);
        }
    }

    public ExaminationDto.Response toDto(Examination e) {
        ExaminationDto.Response dto = new ExaminationDto.Response();
        dto.setId(e.getId());
        dto.setExamCode(e.getExamCode());
        dto.setTitle(e.getTitle());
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
        return dto;
    }
}

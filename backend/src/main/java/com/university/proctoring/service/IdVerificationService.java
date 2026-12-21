package com.university.proctoring.service;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.IdVerificationDto;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.entity.enums.VerificationStatus;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.repository.IdVerificationRepository;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class IdVerificationService {

    private final IdVerificationRepository idVerificationRepository;
    private final StudentService studentService;
    private final AdminRepository adminRepository;
    private final StorageService storageService;
    private final AiEngineClient aiEngineClient;
    private final NotificationService notificationService;

    public IdVerificationService(
            IdVerificationRepository idVerificationRepository,
            StudentService studentService,
            AdminRepository adminRepository,
            StorageService storageService,
            AiEngineClient aiEngineClient,
            NotificationService notificationService
    ) {
        this.idVerificationRepository = idVerificationRepository;
        this.studentService = studentService;
        this.adminRepository = adminRepository;
        this.storageService = storageService;
        this.aiEngineClient = aiEngineClient;
        this.notificationService = notificationService;
    }

    @Transactional
    public IdVerificationDto.Response submitIdCard(Long studentId, MultipartFile file, String captureMethod) {
        Student student = studentService.findEntity(studentId);
        StorageService.StoredFile stored = storageService.storeImage(file, "id-cards");

        IdVerification verification = new IdVerification();
        verification.setStudent(student);
        verification.setIdCardImageUrl(stored.url());
        verification.setStorageProvider(stored.provider());
        verification.setCaptureMethod(captureMethod != null && !captureMethod.isBlank() ? captureMethod.toUpperCase() : "UPLOAD");
        verification.setStatus(VerificationStatus.PENDING);

        IdVerification saved = idVerificationRepository.save(verification);
        aiEngineClient.dispatchIdVerificationRequest(saved.getId(), student.getStudentCode(), saved.getIdCardImageUrl());

        notificationService.send(
                RecipientType.ADMIN,
                null,
                "New Student ID Verification Submitted",
                student.getFullName() + " (" + student.getStudentCode() + ") submitted an institutional ID card for verification.",
                NotificationCategory.VERIFICATION
        );
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public IdVerificationDto.Response getLatestForStudent(Long studentId) {
        studentService.findEntity(studentId);
        return idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(studentId)
                .map(this::toDto)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public List<IdVerificationDto.Response> listAll(VerificationStatus status) {
        List<IdVerification> items = status != null
                ? idVerificationRepository.findByStatusOrderBySubmittedAtDesc(status)
                : idVerificationRepository.findAllByOrderBySubmittedAtDesc();
        return items.stream().map(this::toDto).toList();
    }

    @Transactional
    public IdVerificationDto.Response review(Long verificationId, IdVerificationDto.ReviewRequest req) {
        IdVerification verification = idVerificationRepository.findById(verificationId)
                .orElseThrow(() -> new ResourceNotFoundException("ID verification record not found: " + verificationId));
        verification.setStatus(req.getStatus());
        verification.setReviewerRemarks(req.getReviewerRemarks());
        verification.setReviewedAt(LocalDateTime.now());
        if (req.getAdminId() != null) {
            Admin admin = adminRepository.findById(req.getAdminId()).orElse(null);
            verification.setReviewedBy(admin);
        }
        IdVerification saved = idVerificationRepository.save(verification);

        notificationService.send(
                RecipientType.STUDENT,
                verification.getStudent(),
                "ID Verification Status Updated: " + saved.getStatus(),
                "Your college ID verification has been marked as " + saved.getStatus()
                        + (req.getReviewerRemarks() != null && !req.getReviewerRemarks().isBlank() ? ". Remarks: " + req.getReviewerRemarks() : "."),
                NotificationCategory.VERIFICATION
        );
        return toDto(saved);
    }

    @Transactional
    public IdVerificationDto.Response applyAiCallback(AiIntegrationDto.IdVerificationCallback callback) {
        IdVerification verification = idVerificationRepository.findById(callback.getVerificationId())
                .orElseThrow(() -> new ResourceNotFoundException("ID verification record not found: " + callback.getVerificationId()));
        verification.setAiConfidenceScore(callback.getConfidenceScore());
        verification.setAiExtractedCode(callback.getExtractedStudentCode());
        verification.setAiMatchRemarks(callback.getRemarks());
        verification.setStatus(callback.getRecommendedStatus());
        verification.setReviewedAt(LocalDateTime.now());
        return toDto(idVerificationRepository.save(verification));
    }

    public IdVerificationDto.Response toDto(IdVerification v) {
        IdVerificationDto.Response dto = new IdVerificationDto.Response();
        dto.setId(v.getId());
        dto.setStudentId(v.getStudent().getId());
        dto.setStudentCode(v.getStudent().getStudentCode());
        dto.setStudentName(v.getStudent().getFullName());
        dto.setDepartment(v.getStudent().getDepartment());
        dto.setIdCardImageUrl(v.getIdCardImageUrl());
        dto.setStorageProvider(v.getStorageProvider());
        dto.setCaptureMethod(v.getCaptureMethod());
        dto.setStatus(v.getStatus());
        dto.setAiConfidenceScore(v.getAiConfidenceScore());
        dto.setAiExtractedCode(v.getAiExtractedCode());
        dto.setAiMatchRemarks(v.getAiMatchRemarks());
        dto.setReviewerRemarks(v.getReviewerRemarks());
        dto.setSubmittedAt(v.getSubmittedAt());
        dto.setReviewedAt(v.getReviewedAt());
        return dto;
    }
}

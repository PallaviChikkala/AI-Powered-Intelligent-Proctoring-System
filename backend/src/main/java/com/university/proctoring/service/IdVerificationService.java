package com.university.proctoring.service;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.IdVerificationDto;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.entity.enums.VerificationStatus;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.IdVerificationRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class IdVerificationService {

    private static final BigDecimal MIN_AUTO_APPROVE_CONFIDENCE = new BigDecimal("75.00");

    private final IdVerificationRepository idVerificationRepository;
    private final StudentService studentService;
    private final ExaminationRepository examinationRepository;
    private final AdminRepository adminRepository;
    private final StorageService storageService;
    private final AiEngineClient aiEngineClient;
    private final NotificationService notificationService;

    public IdVerificationService(
            IdVerificationRepository idVerificationRepository,
            StudentService studentService,
            ExaminationRepository examinationRepository,
            AdminRepository adminRepository,
            StorageService storageService,
            AiEngineClient aiEngineClient,
            NotificationService notificationService
    ) {
        this.idVerificationRepository = idVerificationRepository;
        this.studentService = studentService;
        this.examinationRepository = examinationRepository;
        this.adminRepository = adminRepository;
        this.storageService = storageService;
        this.aiEngineClient = aiEngineClient;
        this.notificationService = notificationService;
    }

    @Transactional
    public IdVerificationDto.Response submitIdCard(Long studentId, MultipartFile file, String captureMethod) {
        return submitIdCard(studentId, null, file, captureMethod);
    }

    @Transactional
    public IdVerificationDto.Response submitIdCard(
            Long studentId,
            Long examinationId,
            MultipartFile file,
            String captureMethod
    ) {
        Student student = studentService.findEntity(studentId);
        Examination examination = examinationId != null
                ? examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId))
                : null;

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (Exception ex) {
            rawBytes = new byte[0];
        }

        StorageService.StoredFile stored = storageService.storeImage(file, "id-cards");

        IdVerification verification = new IdVerification();
        verification.setStudent(student);
        verification.setExamination(examination);
        verification.setIdCardImageUrl(stored.url());
        verification.setStorageProvider(stored.provider());
        verification.setCaptureMethod(captureMethod != null && !captureMethod.isBlank() ? captureMethod.toUpperCase() : "UPLOAD");
        verification.setStatus(VerificationStatus.PENDING);

        IdVerification saved = idVerificationRepository.save(verification);

        Map<String, Object> syncAnalysis = rawBytes.length > 0
                ? aiEngineClient.analyzeIdCardSync(rawBytes, file.getOriginalFilename(), student.getStudentCode(), student.getFullName())
                : null;

        if (syncAnalysis != null) {
            applyOcrResult(saved, student, syncAnalysis);
            saved = idVerificationRepository.save(saved);
        } else {
            aiEngineClient.dispatchIdVerificationRequest(saved.getId(), student.getStudentCode(), saved.getIdCardImageUrl());
        }

        notificationService.send(
                RecipientType.ADMIN,
                null,
                "ID Verification Submitted (" + saved.getStatus() + ")",
                student.getFullName() + " (" + student.getStudentCode() + ") submitted an ID card. Status: " + saved.getStatus(),
                NotificationCategory.VERIFICATION
        );
        return toDto(saved);
    }

    private void applyOcrResult(IdVerification verification, Student student, Map<String, Object> analysis) {
        String extractedCode = analysis.get("extractedStudentCode") != null
                ? String.valueOf(analysis.get("extractedStudentCode")).trim()
                : null;
        String extractedName = analysis.get("extractedName") != null
                ? String.valueOf(analysis.get("extractedName")).trim()
                : null;
        BigDecimal confidence = analysis.get("confidenceScore") instanceof Number num
                ? BigDecimal.valueOf(num.doubleValue())
                : BigDecimal.ZERO;
        String remarks = analysis.get("remarks") != null ? String.valueOf(analysis.get("remarks")) : null;
        String rawRec = analysis.get("recommendedStatus") != null
                ? String.valueOf(analysis.get("recommendedStatus")).trim().toUpperCase(Locale.ROOT)
                : "PENDING";

        verification.setAiConfidenceScore(confidence);
        verification.setAiExtractedCode(extractedCode);
        verification.setAiExtractedName(extractedName);
        verification.setAiMatchRemarks(remarks);

        if ("RETRY_REQUIRED".equals(rawRec)) {
            verification.setStatus(VerificationStatus.RETRY_REQUIRED);
            verification.setFailureReason(remarks != null ? remarks : "Image quality too low; please retry.");
            return;
        }
        if ("FAILED".equals(rawRec)) {
            verification.setStatus(VerificationStatus.FAILED);
            verification.setFailureReason(remarks != null ? remarks : "Extracted ID details do not match master sheet record.");
            return;
        }
        if ("VERIFIED".equals(rawRec)) {
            boolean codeMatches = extractedCode != null && normalizeCode(extractedCode).equals(normalizeCode(student.getStudentCode()));
            boolean nameMatches = extractedName != null && isNormalizedNameMatch(extractedName, student.getFullName());
            if (codeMatches && nameMatches && confidence.compareTo(MIN_AUTO_APPROVE_CONFIDENCE) >= 0) {
                verification.setStatus(VerificationStatus.VERIFIED);
                verification.setReviewedAt(LocalDateTime.now());
                verification.setFailureReason(null);
            } else if (!codeMatches) {
                verification.setStatus(VerificationStatus.FAILED);
                verification.setFailureReason("Registration number mismatch between ID card and master sheet.");
            } else if (!nameMatches) {
                verification.setStatus(VerificationStatus.FAILED);
                verification.setFailureReason("Student name mismatch between ID card and master sheet.");
            } else {
                verification.setStatus(VerificationStatus.RETRY_REQUIRED);
                verification.setFailureReason("OCR confidence (" + confidence + "%) below threshold; please upload a clearer ID card image.");
            }
            return;
        }

        // Automatic verification only: never queue for manual officer approval.
        verification.setStatus(VerificationStatus.RETRY_REQUIRED);
        verification.setFailureReason(remarks != null && !remarks.isBlank()
                ? remarks
                : "Could not automatically read and verify your ID card. Please upload a clearer photo and try again.");
    }

    private static String normalizeCode(String raw) {
        if (raw == null) return "";
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    public static boolean isNormalizedNameMatch(String candidateName, String expectedName) {
        String a = normalizeName(candidateName);
        String b = normalizeName(expectedName);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        String[] tokens = b.split(" ");
        int hits = 0;
        for (String t : tokens) {
            if (t.length() >= 2 && a.contains(t)) {
                hits++;
            }
        }
        return hits >= Math.max(1, tokens.length - 1);
    }

    private static String normalizeName(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    @Transactional(readOnly = true)
    public IdVerificationDto.Response getLatestForStudent(Long studentId) {
        return getLatestForStudent(studentId, null);
    }

    @Transactional(readOnly = true)
    public IdVerificationDto.Response getLatestForStudent(Long studentId, Long examinationId) {
        studentService.findEntity(studentId);
        if (examinationId != null) {
            var scoped = idVerificationRepository.findTopByStudentIdAndExaminationIdOrderBySubmittedAtDesc(studentId, examinationId);
            if (scoped.isPresent()) {
                return toDto(scoped.get());
            }
        }
        return idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(studentId)
                .map(this::toDto)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public byte[] loadProtectedImageBytes(Long verificationId) {
        IdVerification verification = idVerificationRepository.findById(verificationId)
                .orElseThrow(() -> new ResourceNotFoundException("ID verification record not found: " + verificationId));
        SecurityUtils.resolveAuthorizedStudentId(verification.getStudent().getId());
        Path path = storageService.resolveLocalPath(verification.getIdCardImageUrl());
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Stored ID card image file not found.");
        }
        try {
            return Files.readAllBytes(path);
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read stored ID card image.");
        }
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
        if (req.getStatus() == VerificationStatus.FAILED || req.getStatus() == VerificationStatus.REJECTED || req.getStatus() == VerificationStatus.RETRY_REQUIRED) {
            verification.setFailureReason(req.getReviewerRemarks());
        } else {
            verification.setFailureReason(null);
        }
        verification.setReviewedAt(LocalDateTime.now());
        Long adminId = req.getAdminId() != null
                ? req.getAdminId()
                : SecurityUtils.getCurrentUser().map(AuthenticatedUser::adminId).orElse(null);
        if (adminId != null) {
            Admin admin = adminRepository.findById(adminId).orElse(null);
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
        Student student = verification.getStudent();
        BigDecimal conf = callback.getConfidenceScore() != null ? callback.getConfidenceScore() : BigDecimal.ZERO;
        verification.setAiConfidenceScore(conf);
        verification.setAiExtractedCode(callback.getExtractedStudentCode());
        verification.setAiMatchRemarks(callback.getRemarks());

        if (callback.getRecommendedStatus() == VerificationStatus.VERIFIED) {
            boolean codeMatch = callback.getExtractedStudentCode() != null
                    && callback.getExtractedStudentCode().equalsIgnoreCase(student.getStudentCode());
            if (!codeMatch) {
                verification.setStatus(VerificationStatus.FAILED);
                verification.setFailureReason("Registration number mismatch on ID card.");
            } else if (conf.compareTo(MIN_AUTO_APPROVE_CONFIDENCE) < 0) {
                verification.setStatus(VerificationStatus.RETRY_REQUIRED);
                verification.setFailureReason("Low OCR confidence (" + conf + "%). Retry required.");
            } else {
                verification.setStatus(VerificationStatus.VERIFIED);
                verification.setFailureReason(null);
            }
        } else {
            verification.setStatus(callback.getRecommendedStatus());
            if (callback.getRecommendedStatus() != VerificationStatus.PENDING) {
                verification.setFailureReason(callback.getRemarks());
            }
        }
        verification.setReviewedAt(LocalDateTime.now());
        return toDto(idVerificationRepository.save(verification));
    }

    public IdVerificationDto.Response toDto(IdVerification v) {
        IdVerificationDto.Response dto = new IdVerificationDto.Response();
        dto.setId(v.getId());
        dto.setStudentId(v.getStudent().getId());
        dto.setExaminationId(v.getExamination() != null ? v.getExamination().getId() : null);
        dto.setStudentCode(v.getStudent().getStudentCode());
        dto.setStudentName(v.getStudent().getFullName());
        dto.setDepartment(v.getStudent().getDepartment());
        dto.setIdCardImageUrl("/api/id-verification/" + v.getId() + "/image");
        dto.setStorageProvider(v.getStorageProvider());
        dto.setCaptureMethod(v.getCaptureMethod());
        dto.setStatus(v.getStatus());
        dto.setAiConfidenceScore(v.getAiConfidenceScore());
        dto.setAiExtractedCode(v.getAiExtractedCode());
        dto.setAiExtractedName(v.getAiExtractedName());
        dto.setAiMatchRemarks(v.getAiMatchRemarks());
        dto.setFailureReason(v.getFailureReason());
        dto.setReviewerRemarks(v.getReviewerRemarks());
        dto.setSubmittedAt(v.getSubmittedAt());
        dto.setReviewedAt(v.getReviewedAt());
        return dto;
    }
}

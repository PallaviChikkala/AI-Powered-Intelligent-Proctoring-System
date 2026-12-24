package com.university.proctoring.service;

import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.entity.ExamQuestion;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.repository.ExamQuestionRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class QuestionService {

    public record ImagePayload(byte[] bytes, String contentType, String originalName) {}

    private final QuestionRepository questionRepository;
    private final AdminRepository adminRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final StorageService storageService;
    private final ExaminationService examinationService;

    public QuestionService(
            QuestionRepository questionRepository,
            AdminRepository adminRepository,
            ExamQuestionRepository examQuestionRepository,
            StorageService storageService,
            ExaminationService examinationService
    ) {
        this.questionRepository = questionRepository;
        this.adminRepository = adminRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.storageService = storageService;
        this.examinationService = examinationService;
    }

    @Transactional(readOnly = true)
    public List<QuestionDto.Response> listFiltered(
            String subject,
            String topic,
            DifficultyLevel difficulty,
            QuestionSourceType sourceType,
            ApprovalStatus approvalStatus
    ) {
        String subj = (subject != null && !subject.isBlank() && !"ALL".equalsIgnoreCase(subject)) ? subject.trim() : null;
        String top = (topic != null && !topic.isBlank()) ? topic.trim() : null;
        return questionRepository.findFiltered(subj, top, difficulty, sourceType, approvalStatus)
                .stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public QuestionDto.Response getById(Long id) {
        return toDto(findEntity(id));
    }

    public Question findEntity(Long id) {
        return questionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + id));
    }

    @Transactional
    public QuestionDto.Response create(QuestionDto.CreateOrUpdateRequest req, Long aiJobId) {
        validateQuestion(req);
        Question question = new Question();
        applyRequest(question, req);
        question.setAiJobId(aiJobId);
        Admin owner = resolveCurrentOfficerAdmin();
        if (owner != null) {
            question.setCreatedBy(owner);
        }
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public QuestionDto.Response createExtracted(
            QuestionDto.CreateOrUpdateRequest req,
            Long aiJobId,
            String sourceQuestionNumber,
            String sourcePageNumbers,
            Double extractionConfidence,
            String extractionStatus,
            String extractionNotes,
            int questionOrder
    ) {
        // Extracted PDF questions may lack an answer key or full options in the source PDF;
        // persist them verbatim as DRAFT for officer review (approval validation enforces completeness later).
        if (req.getQuestionText() == null || req.getQuestionText().isBlank()) {
            throw new BadRequestException("Extracted question text cannot be empty.");
        }
        Question question = new Question();
        applyRequest(question, req);
        question.setSourceType(QuestionSourceType.PDF_EXTRACTED);
        question.setApprovalStatus(ApprovalStatus.DRAFT);
        question.setAiJobId(aiJobId);
        question.setQuestionOrder(questionOrder);
        question.setSourceQuestionNumber(sourceQuestionNumber);
        question.setSourcePageNumbers(sourcePageNumbers);
        question.setExtractionConfidence(extractionConfidence);
        question.setExtractionStatus(extractionStatus);
        question.setExtractionNotes(extractionNotes);
        Admin owner = resolveCurrentOfficerAdmin();
        if (owner != null) {
            question.setCreatedBy(owner);
        }
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public QuestionDto.Response update(Long id, QuestionDto.CreateOrUpdateRequest req) {
        validateQuestion(req);
        Question question = findEntity(id);
        enforceOwnership(question);
        applyRequest(question, req);
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public QuestionDto.Response updateApproval(Long id, ApprovalStatus status) {
        Question question = findEntity(id);
        enforceOwnership(question);
        if (status == ApprovalStatus.APPROVED) {
            String err = validateForApproval(question);
            if (err != null) {
                throw new BadRequestException("Cannot approve invalid question: " + err);
            }
        }
        question.setApprovalStatus(status);
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public java.util.Map<String, Object> approveAll(List<Long> questionIds) {
        List<Question> candidates;
        if (questionIds != null && !questionIds.isEmpty()) {
            candidates = questionRepository.findAllById(
                    questionIds.stream().filter(java.util.Objects::nonNull).distinct().toList()
            );
        } else {
            candidates = questionRepository.findFiltered(
                    null, null, null, QuestionSourceType.AI_GENERATED, ApprovalStatus.DRAFT
            );
        }
        int approvedCount = 0;
        int alreadyApprovedCount = 0;
        List<Long> approvedIds = new java.util.ArrayList<>();
        List<java.util.Map<String, Object>> invalidItems = new java.util.ArrayList<>();

        for (Question q : candidates) {
            if (q.getApprovalStatus() == ApprovalStatus.APPROVED) {
                alreadyApprovedCount++;
                continue;
            }
            if (q.getApprovalStatus() == ApprovalStatus.REJECTED) {
                continue;
            }
            try {
                enforceOwnership(q);
            } catch (ForbiddenException ex) {
                invalidItems.add(java.util.Map.of("id", q.getId(), "reason", ex.getMessage()));
                continue;
            }
            String err = validateForApproval(q);
            if (err != null) {
                invalidItems.add(java.util.Map.of("id", q.getId(), "reason", err));
                continue;
            }
            q.setApprovalStatus(ApprovalStatus.APPROVED);
            questionRepository.save(q);
            approvedIds.add(q.getId());
            approvedCount++;
        }

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("approvedCount", approvedCount);
        result.put("skippedAlreadyApprovedCount", alreadyApprovedCount);
        result.put("invalidCount", invalidItems.size());
        result.put("approvedIds", approvedIds);
        result.put("invalidItems", invalidItems);
        return result;
    }

    public static String validateForApproval(Question q) {
        if (q == null) return "Question is missing.";
        if (q.getQuestionText() == null || q.getQuestionText().isBlank()) {
            return "Question text is required.";
        }
        if (q.getMarks() == null || q.getMarks() < 1 || q.getMarks() > 100) {
            return "Marks must be between 1 and 100.";
        }
        QuestionType type = q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MCQ;
        List<QuestionOption> opts = q.getOptions() != null ? q.getOptions() : List.of();
        switch (type) {
            case SHORT_ANSWER, PARAGRAPH, THEORY, FILE_UPLOAD, DATE, TIME, LINEAR_SCALE, RATING -> {
                // No options required for subjective questions
            }
            case TRUE_FALSE -> {
                boolean hasBool = q.getCorrectBooleanAnswer() != null;
                boolean hasValidOpts = opts.size() >= 2 && opts.stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                if (!hasBool && !hasValidOpts) {
                    return "True/False question must specify a correct answer.";
                }
            }
            default -> {
                long nonEmptyOpts = opts.stream()
                        .filter(o -> o.getOptionText() != null && !o.getOptionText().isBlank())
                        .count();
                if (nonEmptyOpts < 2) {
                    return "Objective question must have at least 2 non-empty options.";
                }
                long correctCount = opts.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
                if (correctCount == 0) {
                    return "At least one option must be marked as correct.";
                }
            }
        }
        return null;
    }

    @Transactional
    public QuestionDto.Response attachGeneratedImage(Long id, byte[] imageBytes, String filename) {
        Question question = findEntity(id);
        enforceOwnership(question);
        StorageService.StoredFile stored = storageService.storeGeneratedQuestionImageBytes(imageBytes, filename);
        String previousUrl = question.getImageUrl();
        question.setImageUrl(stored.url());
        question.setImageOriginalName(stored.originalFilename());
        question.setImageStorageProvider(stored.provider());
        Question saved = questionRepository.save(question);
        if (previousUrl != null && !previousUrl.equals(stored.url())) {
            storageService.deleteLocalFileIfPresent(previousUrl);
        }
        return toDto(saved);
    }

    @Transactional
    public QuestionDto.Response uploadImage(Long id, MultipartFile file) {
        Question question = findEntity(id);
        enforceOwnership(question);
        StorageService.StoredFile stored = storageService.storeQuestionImage(file);
        String previousUrl = question.getImageUrl();
        question.setImageUrl(stored.url());
        question.setImageOriginalName(stored.originalFilename());
        question.setImageStorageProvider(stored.provider());
        Question saved = questionRepository.save(question);
        if (previousUrl != null && !previousUrl.equals(stored.url())) {
            storageService.deleteLocalFileIfPresent(previousUrl);
        }
        return toDto(saved);
    }

    @Transactional
    public QuestionDto.Response removeImage(Long id) {
        Question question = findEntity(id);
        enforceOwnership(question);
        String previousUrl = question.getImageUrl();
        question.setImageUrl(null);
        question.setImageOriginalName(null);
        question.setImageStorageProvider(null);
        Question saved = questionRepository.save(question);
        if (previousUrl != null) {
            storageService.deleteLocalFileIfPresent(previousUrl);
        }
        return toDto(saved);
    }

    @Transactional
    public QuestionDto.Response attachExtractedImages(Long id, List<byte[]> imagesBytes, List<String> filenames) {
        if (imagesBytes == null || imagesBytes.isEmpty()) {
            return getById(id);
        }
        Question question = findEntity(id);
        enforceOwnership(question);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<java.util.Map<String, String>> extras = new java.util.ArrayList<>();
        for (int i = 0; i < imagesBytes.size(); i++) {
            byte[] bytes = imagesBytes.get(i);
            String fname = (filenames != null && i < filenames.size() && filenames.get(i) != null)
                    ? filenames.get(i)
                    : ("pdf_diagram_" + (i + 1) + ".png");
            StorageService.StoredFile stored = storageService.storeGeneratedQuestionImageBytes(bytes, fname);
            if (i == 0) {
                question.setImageUrl(stored.url());
                question.setImageOriginalName(stored.originalFilename());
                question.setImageStorageProvider(stored.provider());
            } else {
                extras.add(java.util.Map.of(
                        "url", stored.url(),
                        "originalName", stored.originalFilename() != null ? stored.originalFilename() : fname
                ));
            }
        }
        try {
            question.setAdditionalImagesJson(extras.isEmpty() ? null : mapper.writeValueAsString(extras));
        } catch (Exception ex) {
            question.setAdditionalImagesJson(null);
        }
        return toDto(questionRepository.save(question));
    }

    @Transactional(readOnly = true)
    public ImagePayload loadProtectedAdditionalImage(Long questionId, int index) {
        Question question = findEntity(questionId);
        assertCanViewQuestionImage(questionId);
        List<java.util.Map<String, String>> extras = parseAdditionalImages(question.getAdditionalImagesJson());
        if (index < 0 || index >= extras.size()) {
            throw new ResourceNotFoundException("Additional image index out of range: " + index);
        }
        String url = extras.get(index).get("url");
        String name = extras.get(index).get("originalName");
        Path path = storageService.resolveLocalPath(url);
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Additional question image file not found.");
        }
        try {
            return new ImagePayload(Files.readAllBytes(path), storageService.detectImageContentType(path), name);
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read additional question image.");
        }
    }

    @Transactional
    public QuestionDto.Response removeAdditionalImage(Long questionId, int index) {
        Question question = findEntity(questionId);
        enforceOwnership(question);
        List<java.util.Map<String, String>> extras = new java.util.ArrayList<>(parseAdditionalImages(question.getAdditionalImagesJson()));
        if (index < 0 || index >= extras.size()) {
            throw new ResourceNotFoundException("Additional image index out of range: " + index);
        }
        java.util.Map<String, String> removed = extras.remove(index);
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            question.setAdditionalImagesJson(extras.isEmpty() ? null : mapper.writeValueAsString(extras));
        } catch (Exception ex) {
            question.setAdditionalImagesJson(null);
        }
        Question saved = questionRepository.save(question);
        if (removed.get("url") != null) {
            storageService.deleteLocalFileIfPresent(removed.get("url"));
        }
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public ImagePayload loadProtectedImage(Long questionId) {
        Question question = findEntity(questionId);
        if (question.getImageUrl() == null || question.getImageUrl().isBlank()) {
            throw new ResourceNotFoundException("No image attached to question: " + questionId);
        }
        assertCanViewQuestionImage(questionId);
        Path path = storageService.resolveLocalPath(question.getImageUrl());
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Question image file not found.");
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            String contentType = storageService.detectImageContentType(path);
            return new ImagePayload(bytes, contentType, question.getImageOriginalName());
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read question image.");
        }
    }

    private void assertCanViewQuestionImage(Long questionId) {
        if (SecurityUtils.isStudent()) {
            Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
            List<ExamQuestion> links = examQuestionRepository.findByQuestionIdWithExamination(questionId);
            boolean allowed = links.stream()
                    .filter(eq -> eq.getExamination().getStatus() != ExamStatus.DRAFT)
                    .anyMatch(eq -> {
                        try {
                            examinationService.assertStudentEligible(eq.getExamination().getId(), studentId);
                            return true;
                        } catch (Exception ignored) {
                            return false;
                        }
                    });
            if (!allowed) {
                throw new ForbiddenException("You do not have permission to view this question image.");
            }
        }
    }

    public static List<String> buildAdditionalImageUrls(Question q) {
        if (q == null || q.getId() == null || q.getAdditionalImagesJson() == null || q.getAdditionalImagesJson().isBlank()) {
            return List.of();
        }
        List<java.util.Map<String, String>> extras = parseAdditionalImages(q.getAdditionalImagesJson());
        if (extras.isEmpty()) return List.of();
        long v = q.getUpdatedAt() != null ? q.getUpdatedAt().toInstant(ZoneOffset.UTC).toEpochMilli() : 0L;
        List<String> urls = new java.util.ArrayList<>();
        for (int i = 0; i < extras.size(); i++) {
            urls.add("/api/questions/" + q.getId() + "/images/" + i + (v > 0 ? "?v=" + v : ""));
        }
        return urls;
    }

    private static List<java.util.Map<String, String>> parseAdditionalImages(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(
                    json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<java.util.Map<String, String>>>() {}
            );
        } catch (Exception ex) {
            return List.of();
        }
    }

    @Transactional
    public void delete(Long id) {
        Question question = findEntity(id);
        enforceOwnership(question);
        String previousUrl = question.getImageUrl();
        examQuestionRepository.deleteByQuestionId(id);
        questionRepository.delete(question);
        if (previousUrl != null) {
            storageService.deleteLocalFileIfPresent(previousUrl);
        }
    }

    public static String buildPublicImageUrl(Question q) {
        if (q == null || q.getId() == null || q.getImageUrl() == null || q.getImageUrl().isBlank()) {
            return null;
        }
        long v = q.getUpdatedAt() != null ? q.getUpdatedAt().toInstant(ZoneOffset.UTC).toEpochMilli() : 0L;
        return "/api/questions/" + q.getId() + "/image" + (v > 0 ? "?v=" + v : "");
    }

    private void enforceOwnership(Question question) {
        AuthenticatedUser current = SecurityUtils.getCurrentUser().orElse(null);
        if (current == null) return;
        if (question.getCreatedBy() != null && current.adminId() != null
                && !question.getCreatedBy().getId().equals(current.adminId())) {
            throw new ForbiddenException("You do not have permission to modify another officer's question.");
        }
    }

    private Admin resolveCurrentOfficerAdmin() {
        return SecurityUtils.getCurrentUser()
                .map(AuthenticatedUser::adminId)
                .flatMap(adminRepository::findById)
                .orElse(null);
    }

    private void validateQuestion(QuestionDto.CreateOrUpdateRequest req) {
        QuestionType type = req.getQuestionType() != null ? req.getQuestionType() : QuestionType.MCQ;
        List<QuestionDto.OptionItem> options = req.getOptions();

        switch (type) {
            case SHORT_ANSWER, PARAGRAPH, THEORY, FILE_UPLOAD, DATE, TIME, LINEAR_SCALE, RATING -> {
                // Options are optional for constructed-response/subjective items
            }
            case TRUE_FALSE -> {
                boolean hasBool = req.getCorrectBooleanAnswer() != null;
                boolean hasValidOpts = options != null && options.size() >= 2
                        && options.stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                if (!hasBool && !hasValidOpts) {
                    throw new BadRequestException("True/False questions must specify the correct answer.");
                }
            }
            case CHECKBOXES -> {
                if (options == null || options.size() < 2) {
                    throw new BadRequestException("Multiple-select questions must contain at least 2 options.");
                }
                long correctCount = options.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
                if (correctCount == 0) {
                    throw new BadRequestException("At least one option must be marked as correct.");
                }
            }
            default -> {
                if (options == null || options.size() < 2) {
                    throw new BadRequestException("Objective questions must contain at least 2 options.");
                }
                long correctCount = options.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
                if (correctCount == 0) {
                    throw new BadRequestException("At least one option must be marked as correct.");
                }
            }
        }
    }

    private void applyRequest(Question q, QuestionDto.CreateOrUpdateRequest req) {
        QuestionType type = req.getQuestionType() != null ? req.getQuestionType() : QuestionType.MCQ;
        q.setSubject(req.getSubject().trim());
        q.setTopic(req.getTopic() != null && !req.getTopic().isBlank() ? req.getTopic().trim() : req.getSubject().trim());
        q.setDifficulty(req.getDifficulty());
        q.setQuestionType(type);
        q.setQuestionText(req.getQuestionText().trim());
        q.setExplanation(req.getExplanation() != null ? req.getExplanation().trim() : null);
        q.setMarks(req.getMarks());
        q.setCorrectBooleanAnswer(req.getCorrectBooleanAnswer());
        q.setExpectedAnswer(req.getExpectedAnswer() != null ? req.getExpectedAnswer().trim() : null);
        q.setMarkingRubric(req.getMarkingRubric() != null ? req.getMarkingRubric().trim() : null);
        q.setKeywords(req.getKeywords() != null ? req.getKeywords().trim() : null);
        if (req.getSourceType() != null) q.setSourceType(req.getSourceType());
        if (req.getApprovalStatus() != null) q.setApprovalStatus(req.getApprovalStatus());

        q.getOptions().clear();
        List<QuestionDto.OptionItem> incoming = req.getOptions();
        if (type == QuestionType.TRUE_FALSE && (incoming == null || incoming.isEmpty())) {
            boolean ans = Boolean.TRUE.equals(req.getCorrectBooleanAnswer());
            QuestionDto.OptionItem t = new QuestionDto.OptionItem();
            t.setOptionLabel("True");
            t.setOptionText("True");
            t.setIsCorrect(ans);
            t.setSortOrder(0);
            QuestionDto.OptionItem f = new QuestionDto.OptionItem();
            f.setOptionLabel("False");
            f.setOptionText("False");
            f.setIsCorrect(!ans);
            f.setSortOrder(1);
            incoming = List.of(t, f);
        }
        if (incoming != null) {
            int idx = 0;
            for (QuestionDto.OptionItem item : incoming) {
                QuestionOption opt = new QuestionOption();
                opt.setQuestion(q);
                opt.setOptionLabel(item.getOptionLabel().trim());
                opt.setOptionText(item.getOptionText().trim());
                opt.setIsCorrect(Boolean.TRUE.equals(item.getIsCorrect()));
                opt.setSortOrder(item.getSortOrder() != null ? item.getSortOrder() : idx);
                q.getOptions().add(opt);
                idx++;
            }
        }
    }

    public QuestionDto.Response toDto(Question q) {
        QuestionDto.Response dto = new QuestionDto.Response();
        dto.setId(q.getId());
        dto.setSubject(q.getSubject());
        dto.setTopic(q.getTopic());
        dto.setDifficulty(q.getDifficulty());
        dto.setQuestionType(q.getQuestionType());
        dto.setQuestionText(q.getQuestionText());
        dto.setExplanation(q.getExplanation());
        dto.setMarks(q.getMarks());
        dto.setSourceType(q.getSourceType());
        dto.setApprovalStatus(q.getApprovalStatus());
        dto.setCorrectBooleanAnswer(q.getCorrectBooleanAnswer());
        dto.setExpectedAnswer(q.getExpectedAnswer());
        dto.setMarkingRubric(q.getMarkingRubric());
        dto.setKeywords(q.getKeywords());
        dto.setCreatedByAdminId(q.getCreatedBy() != null ? q.getCreatedBy().getId() : null);
        dto.setAiJobId(q.getAiJobId());
        dto.setQuestionOrder(q.getQuestionOrder());
        dto.setImageUrl(buildPublicImageUrl(q));
        dto.setImageOriginalName(q.getImageOriginalName());
        dto.setAdditionalImageUrls(buildAdditionalImageUrls(q));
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
        return dto;
    }
}

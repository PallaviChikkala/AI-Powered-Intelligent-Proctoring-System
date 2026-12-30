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
import com.university.proctoring.repository.ExamAttemptRepository;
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
    private final ExamAttemptRepository examAttemptRepository;
    private final StorageService storageService;
    private final ExaminationService examinationService;

    public QuestionService(
            QuestionRepository questionRepository,
            AdminRepository adminRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAttemptRepository examAttemptRepository,
            StorageService storageService,
            ExaminationService examinationService
    ) {
        this.questionRepository = questionRepository;
        this.adminRepository = adminRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAttemptRepository = examAttemptRepository;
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

    public static final java.util.regex.Pattern CORRUPT_GLYPH_PATTERN =
            java.util.regex.Pattern.compile("[\\ufffd\\u239b-\\u23b3\\u25a0-\\u25ff\\ue000-\\uf8ff\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f]");
    private static final com.fasterxml.jackson.databind.ObjectMapper OPTION_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    public static boolean hasCorruptedGlyphs(String text) {
        return text != null && CORRUPT_GLYPH_PATTERN.matcher(text).find();
    }

    public static String normalizeStorageOptionUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String trimmed = url.trim();
        if (trimmed.startsWith("/uploads/question-options/")) {
            return trimmed;
        }
        int marker = trimmed.indexOf("/option-images/");
        if (marker >= 0) {
            String filePart = trimmed.substring(marker + "/option-images/".length());
            int qIdx = filePart.indexOf('?');
            if (qIdx >= 0) filePart = filePart.substring(0, qIdx);
            if (!filePart.isBlank() && !filePart.contains("/") && !filePart.contains("\\") && !filePart.contains("..")) {
                return "/uploads/question-options/" + filePart;
            }
        }
        return null;
    }

    public static String buildPublicOptionImageUrl(Long questionId, String storageUrl) {
        if (questionId == null || storageUrl == null || storageUrl.isBlank()) return null;
        String norm = normalizeStorageOptionUrl(storageUrl);
        if (norm == null) return storageUrl;
        String fname = norm.substring("/uploads/question-options/".length());
        return "/api/questions/" + questionId + "/option-images/" + fname;
    }

    public static List<QuestionDto.OptionContentBlock> parseOptionBlocks(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return OPTION_MAPPER.readValue(
                    json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<QuestionDto.OptionContentBlock>>() {}
            );
        } catch (Exception ex) {
            return List.of();
        }
    }

    public static List<QuestionDto.OptionContentBlock> buildPublicOptionBlocks(Long questionId, QuestionOption o) {
        List<QuestionDto.OptionContentBlock> raw = parseOptionBlocks(o.getContentBlocksJson());
        if (raw.isEmpty()) {
            return List.of();
        }
        List<QuestionDto.OptionContentBlock> out = new java.util.ArrayList<>();
        for (QuestionDto.OptionContentBlock b : raw) {
            if (b == null || b.getType() == null) continue;
            if ("image".equalsIgnoreCase(b.getType())) {
                String pubUrl = buildPublicOptionImageUrl(questionId, b.getUrl());
                if (pubUrl != null && !pubUrl.isBlank()) {
                    out.add(new QuestionDto.OptionContentBlock("image", null, pubUrl, b.getOriginalName()));
                }
            } else {
                out.add(new QuestionDto.OptionContentBlock("text", b.getText() != null ? b.getText() : "", null, null));
            }
        }
        return out;
    }

    public static boolean optionHasContent(QuestionOption o) {
        if (o == null) return false;
        if (o.getOptionText() != null && !o.getOptionText().isBlank()) return true;
        if (o.getImageUrl() != null && !o.getImageUrl().isBlank()) return true;
        for (QuestionDto.OptionContentBlock b : parseOptionBlocks(o.getContentBlocksJson())) {
            if (b == null) continue;
            if ("image".equalsIgnoreCase(b.getType()) && b.getUrl() != null && !b.getUrl().isBlank()) return true;
            if ("text".equalsIgnoreCase(b.getType()) && b.getText() != null && !b.getText().isBlank()) return true;
        }
        return false;
    }

    public static QuestionDto.OptionItem toOptionItemDto(Long questionId, QuestionOption o) {
        QuestionDto.OptionItem oi = new QuestionDto.OptionItem();
        oi.setId(o.getId());
        oi.setOptionLabel(o.getOptionLabel());
        oi.setOptionText(o.getOptionText() != null ? o.getOptionText() : "");
        oi.setContentBlocks(buildPublicOptionBlocks(questionId, o));
        oi.setImageUrl(buildPublicOptionImageUrl(questionId, o.getImageUrl()));
        oi.setSourceImageUrl(buildPublicOptionImageUrl(questionId, o.getSourceImageUrl()));
        oi.setNeedsReview(Boolean.TRUE.equals(o.getNeedsReview()));
        oi.setReviewReason(o.getReviewReason());
        oi.setIsCorrect(o.getIsCorrect());
        oi.setSortOrder(o.getSortOrder());
        return oi;
    }

    public static String validateForApproval(Question q) {
        if (q == null) return "Question is missing.";
        if (q.getQuestionText() == null || q.getQuestionText().isBlank()) {
            return "Question text is required.";
        }
        if (hasCorruptedGlyphs(q.getQuestionText())) {
            return "Question text contains corrupted PDF font glyphs (□/▯/missing Unicode). Fix the text or attach the original PDF crop before approving.";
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
                Boolean boolAns = q.getCorrectBooleanAnswer();
                boolean hasValidOpts = opts.size() >= 2 && opts.stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                if (boolAns == null && !hasValidOpts) {
                    return "True/False question must specify a correct answer.";
                }
                if (boolAns != null && !opts.isEmpty()) {
                    long markedTrue = opts.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
                    if (markedTrue > 1) {
                        return "True/False question cannot mark multiple options as correct.";
                    }
                    if (markedTrue == 1) {
                        String correctLabel = opts.stream()
                                .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                .findFirst()
                                .map(o -> (o.getOptionLabel() != null ? o.getOptionLabel() : o.getOptionText()))
                                .orElse("");
                        boolean optSaysTrue = "true".equalsIgnoreCase(correctLabel.trim());
                        boolean optSaysFalse = "false".equalsIgnoreCase(correctLabel.trim());
                        if ((optSaysTrue && !boolAns) || (optSaysFalse && boolAns)) {
                            return "True/False answer key mismatch: correctBooleanAnswer (" + boolAns
                                    + ") contradicts the marked option (" + correctLabel + ").";
                        }
                    }
                }
            }
            default -> {
                java.util.Set<String> seenOptKeys = new java.util.HashSet<>();
                for (QuestionOption o : opts) {
                    if (hasCorruptedGlyphs(o.getOptionText())) {
                        return "Option " + o.getOptionLabel() + " contains corrupted PDF font glyphs. Replace with the original PDF image or fix the text before approving.";
                    }
                    if (Boolean.TRUE.equals(o.getNeedsReview())) {
                        return "Option " + o.getOptionLabel() + " is flagged for math review (" +
                                (o.getReviewReason() != null ? o.getReviewReason() : "verify against source PDF") + ").";
                    }
                    String optText = o.getOptionText() != null ? o.getOptionText().trim() : "";
                    if (!optText.isEmpty() && (o.getImageUrl() == null || o.getImageUrl().isBlank())) {
                        String normKey = optText.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
                        if (!seenOptKeys.add(normKey)) {
                            return "Duplicate option text detected: '" + optText + "'.";
                        }
                    }
                    if (Boolean.TRUE.equals(o.getIsCorrect())) {
                        String techErr = validateTechnicalAnswerKey(q, optText);
                        if (techErr != null) {
                            return "Option " + o.getOptionLabel() + " has an invalid answer key: " + techErr;
                        }
                    }
                }
                long nonEmptyOpts = opts.stream()
                        .filter(QuestionService::optionHasContent)
                        .count();
                if (nonEmptyOpts < 2) {
                    return "Objective question must have at least 2 non-empty options (text or image).";
                }
                long correctCount = opts.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
                if (type == QuestionType.MCQ && correctCount != 1) {
                    return "MCQ must have exactly 1 correct option (found " + correctCount + ").";
                }
                if (correctCount == 0) {
                    return "At least one option must be marked as correct.";
                }
            }
        }
        return null;
    }

    private static final java.util.regex.Pattern JK_MAP_PATTERN =
            java.util.regex.Pattern.compile("j\\s*=\\s*([01])\\s*,\\s*k\\s*=\\s*([01])\\s*(?:gives|produces|->|:|=>)\\s*([^;]+)",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String validateTechnicalAnswerKey(Question q, String optionText) {
        if (optionText == null || optionText.isBlank()) return null;
        String lowerOpt = optionText.toLowerCase(java.util.Locale.ROOT);
        String ctx = ((q.getQuestionText() != null ? q.getQuestionText() : "") + " "
                + (q.getTopic() != null ? q.getTopic() : "")).toLowerCase(java.util.Locale.ROOT);

        // 1. JK flip-flop characteristic table check (00=No change, 01=Reset, 10=Set, 11=Complement)
        if (ctx.contains("jk")) {
            java.util.regex.Matcher m = JK_MAP_PATTERN.matcher(lowerOpt);
            while (m.find()) {
                String jk = m.group(1) + m.group(2);
                String rhs = m.group(3);
                boolean hasReset = rhs.contains("reset") || rhs.contains("= 0");
                boolean hasSet = java.util.regex.Pattern.compile("\\bset\\b").matcher(rhs).find() || rhs.contains("= 1");
                boolean ok = switch (jk) {
                    case "00" -> rhs.contains("no change") || (rhs.contains("q(t)") && !rhs.contains("q'(t)"));
                    case "01" -> hasReset && !hasSet;
                    case "10" -> hasSet && !hasReset;
                    case "11" -> rhs.contains("complement") || rhs.contains("q'(t)");
                    default -> true;
                };
                if (!ok) {
                    return "JK flip-flop mapping J=" + m.group(1) + ", K=" + m.group(2)
                            + " contradicts characteristic table (00=No change, 01=Reset, 10=Set, 11=Complement).";
                }
            }
        }

        // 2. KCL/KVL cross-label sanity check
        boolean claimsKclOnly = (lowerOpt.contains("kirchhoff current law") || lowerOpt.contains("kcl"))
                && !lowerOpt.contains("kirchhoff voltage law") && !lowerOpt.contains("kvl")
                && !lowerOpt.contains("differs") && !lowerOpt.contains("rather than") && !lowerOpt.contains(" vs");
        if (claimsKclOnly && lowerOpt.contains("voltage") && lowerOpt.contains("closed loop")) {
            return "Option attributes Kirchhoff's Voltage Law (closed-loop voltage) to KCL.";
        }
        boolean claimsKvlOnly = (lowerOpt.contains("kirchhoff voltage law") || lowerOpt.contains("kvl"))
                && !lowerOpt.contains("kirchhoff current law") && !lowerOpt.contains("kcl")
                && !lowerOpt.contains("differs") && !lowerOpt.contains("rather than") && !lowerOpt.contains(" vs");
        if (claimsKvlOnly && lowerOpt.contains("currents") && lowerOpt.contains("junction")) {
            return "Option attributes Kirchhoff's Current Law (junction current) to KVL.";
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
    public ImagePayload loadProtectedOptionImage(Long questionId, String filename) {
        if (filename == null || filename.isBlank() || !filename.matches("^[a-zA-Z0-9._-]+$")) {
            throw new BadRequestException("Invalid option image filename.");
        }
        Question question = findEntity(questionId);
        assertCanViewQuestionImage(questionId);
        String expectedStorageUrl = "/uploads/question-options/" + filename;
        boolean belongsToQuestion = question.getOptions() != null && question.getOptions().stream().anyMatch(o -> {
            if (expectedStorageUrl.equals(o.getImageUrl()) || expectedStorageUrl.equals(o.getSourceImageUrl())) {
                return true;
            }
            return parseOptionBlocks(o.getContentBlocksJson()).stream()
                    .anyMatch(b -> b != null && "image".equalsIgnoreCase(b.getType())
                            && expectedStorageUrl.equals(normalizeStorageOptionUrl(b.getUrl())));
        });
        if (!belongsToQuestion) {
            throw new ResourceNotFoundException("Option image not found for question " + questionId);
        }
        Path path = storageService.resolveLocalPath(expectedStorageUrl);
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Option image file not found.");
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            String contentType = storageService.detectImageContentType(path);
            return new ImagePayload(bytes, contentType, filename);
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read option image.");
        }
    }

    @Transactional
    public java.util.Map<String, String> uploadOptionImage(Long questionId, MultipartFile file) {
        Question question = findEntity(questionId);
        enforceOwnership(question);
        StorageService.StoredFile stored = storageService.storeOptionImage(file);
        return java.util.Map.of(
                "storageUrl", stored.url(),
                "publicUrl", buildPublicOptionImageUrl(questionId, stored.url()),
                "originalName", stored.originalFilename() != null ? stored.originalFilename() : "option_image.png"
        );
    }

    @Transactional
    public void attachExtractedOptionMetadata(
            Long questionId,
            String optionLabel,
            byte[] cropBytes,
            String cropFilename,
            boolean replaceWithCrop,
            boolean needsReview,
            String reviewReason
    ) {
        Question question = findEntity(questionId);
        QuestionOption target = question.getOptions().stream()
                .filter(o -> o.getOptionLabel() != null && o.getOptionLabel().equalsIgnoreCase(optionLabel))
                .findFirst()
                .orElse(null);
        if (target == null) return;

        target.setNeedsReview(needsReview);
        target.setReviewReason(reviewReason);
        if (cropBytes != null && cropBytes.length > 0) {
            StorageService.StoredFile stored = storageService.storeOptionImageBytes(cropBytes, cropFilename);
            target.setSourceImageUrl(stored.url());
            if (replaceWithCrop) {
                target.setImageUrl(stored.url());
                target.setOptionText("");
                try {
                    List<QuestionDto.OptionContentBlock> blocks = List.of(
                            new QuestionDto.OptionContentBlock("image", null, stored.url(), stored.originalFilename())
                    );
                    target.setContentBlocksJson(OPTION_MAPPER.writeValueAsString(blocks));
                } catch (Exception ignored) {}
            }
        }
        questionRepository.save(question);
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
                        Long examId = eq.getExamination().getId();
                        try {
                            examinationService.assertStudentEligible(examId, studentId);
                            return true;
                        } catch (Exception ignored) {
                            return examAttemptRepository
                                    .findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(examId, studentId)
                                    .isPresent();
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
                String textVal = item.getOptionText() != null ? item.getOptionText().trim() : "";

                // Normalize ordered mixed content blocks (text + images) into durable storage paths
                List<QuestionDto.OptionContentBlock> storedBlocks = new java.util.ArrayList<>();
                String firstImgUrl = null;
                if (item.getContentBlocks() != null && !item.getContentBlocks().isEmpty()) {
                    StringBuilder joinedText = new StringBuilder();
                    for (QuestionDto.OptionContentBlock b : item.getContentBlocks()) {
                        if (b == null || b.getType() == null) continue;
                        if ("image".equalsIgnoreCase(b.getType())) {
                            String normUrl = normalizeStorageOptionUrl(b.getUrl());
                            if (normUrl != null) {
                                storedBlocks.add(new QuestionDto.OptionContentBlock("image", null, normUrl, b.getOriginalName()));
                                if (firstImgUrl == null) firstImgUrl = normUrl;
                            }
                        } else {
                            String bt = b.getText() != null ? b.getText() : "";
                            storedBlocks.add(new QuestionDto.OptionContentBlock("text", bt, null, null));
                            if (!bt.isBlank()) {
                                if (joinedText.length() > 0) joinedText.append(" ");
                                joinedText.append(bt.trim());
                            }
                        }
                    }
                    if (!storedBlocks.isEmpty()) {
                        try {
                            opt.setContentBlocksJson(OPTION_MAPPER.writeValueAsString(storedBlocks));
                        } catch (Exception ex) {
                            opt.setContentBlocksJson(null);
                        }
                        textVal = joinedText.toString();
                    }
                }
                if (storedBlocks.isEmpty() && firstImgUrl == null && item.getImageUrl() != null && !item.getImageUrl().isBlank()) {
                    firstImgUrl = normalizeStorageOptionUrl(item.getImageUrl());
                }
                opt.setOptionText(textVal);
                opt.setImageUrl(firstImgUrl);
                opt.setSourceImageUrl(normalizeStorageOptionUrl(item.getSourceImageUrl()));
                opt.setNeedsReview(Boolean.TRUE.equals(item.getNeedsReview()));
                opt.setReviewReason(item.getReviewReason());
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
        dto.setSourceDocumentId(q.getSourceDocumentId());
        dto.setSourceDocumentName(q.getSourceDocumentName());
        dto.setSourceTopic(q.getSourceTopic());
        dto.setSourceChunkRef(q.getSourceChunkRef());
        dto.setCreatedAt(q.getCreatedAt());
        dto.setOptions(q.getOptions().stream().map(o -> toOptionItemDto(q.getId(), o)).toList());
        return dto;
    }
}

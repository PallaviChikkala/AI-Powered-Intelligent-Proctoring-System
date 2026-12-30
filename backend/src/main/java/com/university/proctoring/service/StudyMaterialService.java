package com.university.proctoring.service;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.dto.StudyMaterialDto;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.StudyMaterial;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudyMaterialRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@Service
public class StudyMaterialService {

    private static final Logger log = LoggerFactory.getLogger(StudyMaterialService.class);

    private final StudyMaterialRepository studyMaterialRepository;
    private final QuestionRepository questionRepository;
    private final QuestionService questionService;
    private final StorageService storageService;
    private final AiEngineClient aiEngineClient;
    private final AdminRepository adminRepository;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public StudyMaterialService(
            StudyMaterialRepository studyMaterialRepository,
            QuestionRepository questionRepository,
            QuestionService questionService,
            StorageService storageService,
            AiEngineClient aiEngineClient,
            AdminRepository adminRepository,
            com.fasterxml.jackson.databind.ObjectMapper objectMapper
    ) {
        this.studyMaterialRepository = studyMaterialRepository;
        this.questionRepository = questionRepository;
        this.questionService = questionService;
        this.storageService = storageService;
        this.aiEngineClient = aiEngineClient;
        this.adminRepository = adminRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<StudyMaterialDto.Response> listAll() {
        return studyMaterialRepository.findAllByOrderByCreatedAtDesc()
                .stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public StudyMaterialDto.Response getById(Long id) {
        StudyMaterial sm = studyMaterialRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Study material job not found: " + id));
        return toDto(sm);
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public StudyMaterialDto.Response extractPdfQuestionPaper(
            String title,
            String subject,
            MultipartFile file
    ) {
        return extractQuestionDocument(title, subject, file, null, null, null);
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public StudyMaterialDto.Response extractQuestionDocument(
            String title,
            String subject,
            MultipartFile file,
            Integer startQuestion,
            Integer endQuestion,
            String individualNumbers
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("A PDF, Word (.docx/.doc), or Excel (.xlsx/.xls) file is required.");
        }
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "question_paper.pdf";
        String lower = original.toLowerCase();
        if (!lower.endsWith(".pdf") && !lower.endsWith(".docx") && !lower.endsWith(".doc")
                && !lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new BadRequestException("Unsupported file type. Upload PDF (.pdf), Word (.docx, .doc), or Excel (.xlsx, .xls).");
        }
        if ((startQuestion != null && endQuestion == null) || (startQuestion == null && endQuestion != null)) {
            throw new BadRequestException("Provide both Starting Question Number and Ending Question Number for a range.");
        }
        if (startQuestion != null && endQuestion != null) {
            if (startQuestion <= 0 || endQuestion <= 0) {
                throw new BadRequestException("Question range numbers must be positive integers.");
            }
            if (startQuestion > endQuestion) {
                throw new BadRequestException("Starting question (" + startQuestion + ") cannot exceed ending question (" + endQuestion + ").");
            }
        }

        StorageService.StoredFile stored = storageService.storeDocument(file, "study-materials");
        String effectiveSubject = (subject != null && !subject.isBlank())
                ? subject.trim()
                : original.replaceFirst("(?i)\\.(pdf|docx|doc|xlsx|xls)$", "").replaceAll("[_-]+", " ").trim();
        if (effectiveSubject.isBlank()) effectiveSubject = "General Assessment";

        StudyMaterialSourceType srcType = lower.endsWith(".pdf")
                ? StudyMaterialSourceType.PDF_QUESTION_PAPER
                : (lower.endsWith(".docx") || lower.endsWith(".doc"))
                ? StudyMaterialSourceType.DOCX
                : StudyMaterialSourceType.MULTI_DOCUMENT;

        StudyMaterial sm = new StudyMaterial();
        sm.setTitle(title != null && !title.isBlank() ? title.trim() : original);
        sm.setSubject(effectiveSubject);
        sm.setSourceType(srcType);
        sm.setFileUrl(stored.url());
        sm.setOriginalFilename(stored.originalFilename());
        sm.setRequestedQuantity(0);
        sm.setTargetDifficulty("MIXED");
        sm.setExternalJobReference("DOC-EXT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        sm.setAiJobStatus(AiJobStatus.PROCESSING);
        SecurityUtils.getCurrentUser()
                .map(AuthenticatedUser::adminId)
                .flatMap(adminRepository::findById)
                .ifPresent(sm::setUploadedBy);
        StudyMaterial saved = studyMaterialRepository.save(sm);

        try {
            byte[] fileBytes = file.getBytes();
            Map<String, Object> extResp = aiEngineClient.extractQuestionsFromDocumentBytes(
                    fileBytes, original, startQuestion, endQuestion, individualNumbers
            );
            if (extResp == null || !(extResp.get("questions") instanceof List<?> rawQuestions) || rawQuestions.isEmpty()) {
                throw new BadRequestException("No matching questions could be extracted for the selected filter.");
            }
            if (extResp.get("jobReference") instanceof String ref && !ref.isBlank()) {
                saved.setExternalJobReference(ref);
            }

            // Persist ONLY the filtered questions returned by FastAPI under this unique job ID
            int order = 1;
            for (Object item : rawQuestions) {
                if (!(item instanceof Map<?, ?> map)) continue;
                QuestionDto.CreateOrUpdateRequest qReq = mapExtractedToQuestionRequest(map, effectiveSubject);
                String srcNum = asString(map.get("sourceQuestionNumber"), String.valueOf(order));
                String srcPages = formatPageNumbers(map.get("sourcePageNumbers"));
                Double confidence = map.get("extractionConfidence") instanceof Number n ? n.doubleValue() : null;
                String status = asString(map.get("extractionStatus"), "EXTRACTED");
                String notes = asString(map.get("extractionNotes"), null);

                QuestionDto.Response created = questionService.createExtracted(
                        qReq, saved.getId(), srcNum, srcPages, confidence, status, notes, order
                );

                // Strictly attach ONLY real extracted images from this source file (never generate AI diagrams!)
                if (map.get("extractedImages") instanceof List<?> imgList && !imgList.isEmpty()) {
                    List<byte[]> imgBytes = new ArrayList<>();
                    List<String> imgNames = new ArrayList<>();
                    for (Object imgObj : imgList) {
                        if (imgObj instanceof Map<?, ?> imgMap) {
                            String b64 = asString(imgMap.get("base64"), null);
                            if (b64 != null && !b64.isBlank()) {
                                imgBytes.add(Base64.getDecoder().decode(b64));
                                imgNames.add(asString(imgMap.get("filename"), "extracted_diagram.png"));
                            }
                        }
                    }
                    if (!imgBytes.isEmpty()) {
                        questionService.attachExtractedImages(created.getId(), imgBytes, imgNames);
                    }
                }

                // Attach option-level original PDF crops and review flags (for corrupted math / nested fractions)
                if (map.get("options") instanceof List<?> rawOpts) {
                    for (Object o : rawOpts) {
                        if (o instanceof Map<?, ?> om) {
                            String optLabel = asString(om.get("optionLabel"), null);
                            boolean needsReview = Boolean.TRUE.equals(om.get("needsReview"));
                            String reviewReason = asString(om.get("reviewReason"), null);
                            boolean replaceWithCrop = Boolean.TRUE.equals(om.get("replaceWithCrop"));
                            byte[] cropBytes = null;
                            String cropName = null;
                            if (om.get("sourceCropImage") instanceof Map<?, ?> cropMap) {
                                String b64 = asString(cropMap.get("base64"), null);
                                if (b64 != null && !b64.isBlank()) {
                                    cropBytes = Base64.getDecoder().decode(b64);
                                    cropName = asString(cropMap.get("filename"), "option_crop.png");
                                }
                            }
                            if (optLabel != null && (cropBytes != null || needsReview)) {
                                questionService.attachExtractedOptionMetadata(
                                        created.getId(), optLabel, cropBytes, cropName, replaceWithCrop, needsReview, reviewReason
                                );
                            }
                        }
                    }
                }
                order++;
            }

            questionRepository.flush();
            saved.setRequestedQuantity(order - 1);
            saved.setAiJobStatus(AiJobStatus.COMPLETED);
            saved.setFailureReason(null);
            saved = studyMaterialRepository.saveAndFlush(saved);

            StudyMaterialDto.Response dto = toDto(saved);
            if (extResp.get("pageCount") instanceof Number pn) dto.setPageCount(pn.intValue());
            if (extResp.get("totalDetectedInSource") instanceof Number tn) dto.setTotalDetectedInSource(tn.intValue());
            if (extResp.get("appliedFilter") instanceof String af) dto.setAppliedFilter(af);
            if (extResp.get("ocrUsed") instanceof Boolean b) dto.setOcrUsed(b);
            if (extResp.get("answerKeyDetected") instanceof Boolean b) dto.setAnswerKeyDetected(b);
            if (extResp.get("unassignedImages") instanceof List<?> ul) dto.setUnassignedImageCount(ul.size());
            if (extResp.get("warnings") instanceof List<?> wl) {
                dto.setWarnings(wl.stream().map(String::valueOf).toList());
            }
            return dto;
        } catch (Exception ex) {
            saved.setAiJobStatus(AiJobStatus.FAILED);
            saved.setFailureReason(ex.getMessage());
            studyMaterialRepository.save(saved);
            if (ex instanceof BadRequestException bre) {
                throw bre;
            }
            throw new BadRequestException("Document question extraction failed (original file preserved): " + ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public byte[] renderSourcePdfPage(Long studyMaterialId, int pageNumber, int dpi) {
        StudyMaterial sm = studyMaterialRepository.findById(studyMaterialId)
                .orElseThrow(() -> new ResourceNotFoundException("Study material job not found: " + studyMaterialId));
        java.nio.file.Path path = storageService.resolveLocalPath(sm.getFileUrl());
        if (path == null || !java.nio.file.Files.exists(path)) {
            throw new ResourceNotFoundException("Original PDF file not found on server.");
        }
        try {
            byte[] pdfBytes = java.nio.file.Files.readAllBytes(path);
            return aiEngineClient.renderPdfPagePng(pdfBytes, sm.getOriginalFilename(), pageNumber, dpi);
        } catch (BadRequestException bre) {
            throw bre;
        } catch (Exception ex) {
            throw new BadRequestException("Unable to read source PDF for page preview: " + ex.getMessage());
        }
    }

    private QuestionDto.CreateOrUpdateRequest mapExtractedToQuestionRequest(Map<?, ?> map, String fallbackSubject) {
        QuestionDto.CreateOrUpdateRequest req = new QuestionDto.CreateOrUpdateRequest();
        req.setSubject(fallbackSubject);
        req.setTopic(asString(map.get("sourceQuestionNumber"), null) != null
                ? "Q" + asString(map.get("sourceQuestionNumber"), "")
                : fallbackSubject);
        req.setDifficulty(DifficultyLevel.MEDIUM);
        req.setQuestionType(parseEnum(QuestionType.class, asString(map.get("questionType"), "SHORT_ANSWER"), QuestionType.SHORT_ANSWER));
        req.setQuestionText(asString(map.get("questionText"), ""));
        Object marksObj = map.get("marks");
        req.setMarks(marksObj instanceof Number n ? Math.max(1, Math.min(100, n.intValue())) : 1);
        if (map.get("correctBooleanAnswer") instanceof Boolean b) {
            req.setCorrectBooleanAnswer(b);
        }
        req.setExpectedAnswer(asString(map.get("expectedAnswer"), null));
        req.setSourceType(QuestionSourceType.PDF_EXTRACTED);
        req.setApprovalStatus(ApprovalStatus.DRAFT);

        List<QuestionDto.OptionItem> options = new ArrayList<>();
        if (map.get("options") instanceof List<?> rawOpts) {
            int idx = 0;
            for (Object o : rawOpts) {
                if (o instanceof Map<?, ?> om) {
                    QuestionDto.OptionItem item = new QuestionDto.OptionItem();
                    item.setOptionLabel(asString(om.get("optionLabel"), String.valueOf((char) ('A' + idx))));
                    item.setOptionText(asString(om.get("optionText"), ""));
                    item.setIsCorrect(Boolean.TRUE.equals(om.get("isCorrect")));
                    item.setSortOrder(om.get("sortOrder") instanceof Number sn ? sn.intValue() : idx);
                    options.add(item);
                    idx++;
                }
            }
        }
        req.setOptions(options);
        return req;
    }

    private static String formatPageNumbers(Object raw) {
        if (raw instanceof List<?> list && !list.isEmpty()) {
            return list.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse(null);
        }
        return raw != null ? String.valueOf(raw) : null;
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public StudyMaterialDto.Response submitFileMaterial(
            String title,
            String subject,
            MultipartFile file,
            Integer quantity,
            String difficulty
    ) {
        return submitBatchMaterial(title, subject, List.of(file), quantity, difficulty, null, 2, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> previewCoveragePlan(List<MultipartFile> files, Integer quantity, String difficulty) {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("Select at least one study document (.pdf, .pptx, .docx, .txt, .xlsx) to preview coverage.");
        }
        int safeQty = quantity != null ? Math.max(1, Math.min(quantity, 50)) : 9;
        return aiEngineClient.previewCoveragePlan(files, safeQty, difficulty != null ? difficulty.toUpperCase() : "MIXED");
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public StudyMaterialDto.Response submitBatchMaterial(
            String title,
            String subject,
            List<MultipartFile> files,
            Integer quantity,
            String difficulty,
            String questionTypes,
            Integer marksPerQuestion,
            String topics
    ) {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("At least one study document (.pdf, .pptx, .docx, .txt, .xlsx) is required.");
        }

        // Validate and store each file independently so ONE invalid file never aborts valid siblings!
        List<MultipartFile> validFiles = new ArrayList<>();
        List<StorageService.StoredFile> storedFiles = new ArrayList<>();
        List<Map<String, Object>> failedPreUpload = new ArrayList<>();
        int fileIndex = 1;
        for (MultipartFile f : files) {
            String fname = f != null && f.getOriginalFilename() != null && !f.getOriginalFilename().isBlank()
                    ? f.getOriginalFilename().trim()
                    : "document-" + fileIndex;
            String docId = "doc-" + fileIndex;
            fileIndex++;
            try {
                StorageService.StoredFile stored = storageService.storeDocument(f, "study-materials");
                validFiles.add(f);
                storedFiles.add(stored);
            } catch (Exception ex) {
                String err = ex.getMessage() != null ? ex.getMessage() : "File validation or storage failed.";
                log.warn("Study material pre-upload failed [stage=STORE, docId={}, file={}]: {}", docId, fname, err);
                Map<String, Object> failMeta = new LinkedHashMap<>();
                failMeta.put("docId", docId);
                failMeta.put("filename", fname);
                failMeta.put("sourceType", fname.contains(".") ? fname.substring(fname.lastIndexOf('.') + 1).toUpperCase() : "FILE");
                failMeta.put("pages", 0);
                failMeta.put("ocrUsed", false);
                failMeta.put("charCount", 0);
                failMeta.put("wordCount", 0);
                failMeta.put("chunkCount", 0);
                failMeta.put("status", "FAILED");
                failMeta.put("error", err);
                failMeta.put("topics", List.of());
                failMeta.put("plannedQuestions", 0);
                failMeta.put("generatedQuestions", 0);
                failMeta.put("shortfall", 0);
                failMeta.put("note", err);
                failedPreUpload.add(failMeta);
            }
        }

        if (storedFiles.isEmpty()) {
            String reasons = failedPreUpload.stream()
                    .map(m -> m.get("filename") + ": " + m.get("error"))
                    .reduce((a, b) -> a + "; " + b)
                    .orElse("No valid study documents were uploaded.");
            throw new BadRequestException("None of the uploaded study materials could be processed. " + reasons);
        }

        StorageService.StoredFile primary = storedFiles.get(0);
        String orig = primary.originalFilename() != null ? primary.originalFilename().toLowerCase() : "";
        StudyMaterialSourceType sourceType;
        if (storedFiles.size() > 1) {
            sourceType = StudyMaterialSourceType.MULTI_DOCUMENT;
        } else if (orig.endsWith(".pdf")) {
            sourceType = StudyMaterialSourceType.PDF;
        } else if (orig.endsWith(".pptx")) {
            sourceType = StudyMaterialSourceType.PPTX;
        } else if (orig.endsWith(".txt")) {
            sourceType = StudyMaterialSourceType.TXT;
        } else {
            sourceType = StudyMaterialSourceType.DOCX;
        }

        String joinedNames = storedFiles.stream().map(StorageService.StoredFile::originalFilename)
                .reduce((a, b) -> a + ", " + b).orElse(primary.originalFilename());
        String rawTitle = title != null && !title.isBlank()
                ? title.trim()
                : storedFiles.size() > 1 ? storedFiles.size() + " Study Documents" : primary.originalFilename();

        StudyMaterial sm = new StudyMaterial();
        sm.setTitle(truncate(rawTitle, 200));
        sm.setSubject(truncate(subject != null && !subject.isBlank() ? subject.trim() : "General Placement", 100));
        sm.setSourceType(sourceType);
        sm.setFileUrl(truncate(primary.url(), 512));
        sm.setOriginalFilename(truncate(joinedNames, 512));
        sm.setRequestedQuantity(quantity != null ? quantity : 10);
        sm.setTargetDifficulty(difficulty != null ? difficulty.toUpperCase() : "MIXED");
        sm.setExternalJobReference("AI-JOB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        sm.setAiJobStatus(AiJobStatus.PROCESSING);
        SecurityUtils.getCurrentUser()
                .map(AuthenticatedUser::adminId)
                .flatMap(adminRepository::findById)
                .ifPresent(sm::setUploadedBy);

        StudyMaterial saved = studyMaterialRepository.save(sm);

        try {
            String reqId = saved.getExternalJobReference();
            log.info("Dispatching multi-document generation [reqId={}, jobId={}, fileCount={}, qty={}, difficulty={}]: {}",
                    reqId, saved.getId(), validFiles.size(), saved.getRequestedQuantity(), saved.getTargetDifficulty(),
                    validFiles.stream().map(MultipartFile::getOriginalFilename).toList());
            Map<String, Object> aiResp = aiEngineClient.generateQuestionsSync(
                    validFiles,
                    saved.getSubject(),
                    saved.getRequestedQuantity(),
                    saved.getTargetDifficulty(),
                    questionTypes,
                    marksPerQuestion != null ? marksPerQuestion : 2,
                    topics,
                    reqId
            );
            log.info("Received multi-document response [reqId={}, jobId={}, distribution={}, returnedQuestions={}]",
                    reqId, saved.getId(),
                    aiResp != null ? aiResp.get("distributionSummary") : null,
                    aiResp != null && aiResp.get("questions") instanceof List<?> rl ? rl.size() : 0);
            if (aiResp == null || !(aiResp.get("questions") instanceof List<?> rawQuestions) || rawQuestions.isEmpty()) {
                throw new BadRequestException("AI microservice returned no valid questions.");
            }
            if (aiResp.get("jobReference") instanceof String ref && !ref.isBlank()) {
                saved.setExternalJobReference(truncate(ref, 120));
            }
            if (aiResp.get("extractedText") instanceof String extText) {
                saved.setExtractedText(extText);
            }
            List<Map<String, Object>> combinedDocMeta = new ArrayList<>();
            if (aiResp.get("documents") instanceof List<?> docList && !docList.isEmpty()) {
                for (Object dObj : docList) {
                    if (dObj instanceof Map<?, ?> dm) {
                        Map<String, Object> copy = new LinkedHashMap<>();
                        dm.forEach((k, v) -> copy.put(String.valueOf(k), v));
                        combinedDocMeta.add(copy);
                    }
                }
            }
            combinedDocMeta.addAll(failedPreUpload);
            if (!combinedDocMeta.isEmpty()) {
                try {
                    saved.setDocumentsMetadataJson(objectMapper.writeValueAsString(combinedDocMeta));
                } catch (Exception ignored) {
                }
            }
            int orderIdx = 1;
            for (Object item : rawQuestions) {
                if (item instanceof Map<?, ?> map) {
                    QuestionDto.CreateOrUpdateRequest qReq = mapToQuestionRequest(map, saved.getSubject());
                    QuestionDto.Response created = questionService.create(qReq, saved.getId());
                    String srcDocId = asString(map.get("sourceDocumentId"), null);
                    String srcDoc = asString(map.get("sourceDocument"), null);
                    String srcTopic = asString(map.get("sourceTopic"), asString(map.get("topic"), null));
                    String srcChunk = asString(map.get("sourceChunkRef"), null);
                    final int assignedOrder = orderIdx++;
                    questionRepository.findById(created.getId()).ifPresent(q -> {
                        q.setQuestionOrder(assignedOrder);
                        if (srcDocId != null && !srcDocId.isBlank()) {
                            q.setSourceDocumentId(truncate(srcDocId, 64));
                        }
                        if (srcDoc != null && !srcDoc.isBlank()) {
                            q.setSourceDocumentName(truncate(srcDoc, 255));
                        }
                        if (srcTopic != null && !srcTopic.isBlank()) {
                            q.setSourceTopic(truncate(srcTopic, 160));
                        }
                        if (srcChunk != null && !srcChunk.isBlank()) {
                            q.setSourceChunkRef(truncate(srcChunk, 120));
                        }
                        questionRepository.save(q);
                    });
                    attachDiagramIfPresent(created.getId(), map);
                }
            }
            questionRepository.flush();
            saved.setAiJobStatus(AiJobStatus.COMPLETED);
            saved.setFailureReason(null);
            saved = studyMaterialRepository.saveAndFlush(saved);
            StudyMaterialDto.Response dto = toDto(saved);
            List<String> allWarnings = new ArrayList<>();
            if (aiResp.get("warnings") instanceof List<?> wl) {
                wl.forEach(w -> allWarnings.add(String.valueOf(w)));
            }
            if (!failedPreUpload.isEmpty()) {
                String summary = failedPreUpload.stream()
                        .map(m -> m.get("filename") + " (" + m.get("error") + ")")
                        .reduce((a, b) -> a + ", " + b).orElse("");
                allWarnings.add("Some files failed validation/upload and were skipped: " + summary);
            }
            dto.setWarnings(allWarnings);
            return dto;
        } catch (Exception ex) {
            log.error("Study material generation failed [jobId={}, stage=GENERATE]: {}", saved.getId(), ex.getMessage());
            saved.setAiJobStatus(AiJobStatus.FAILED);
            saved.setFailureReason(truncate(ex.getMessage(), 1000));
            studyMaterialRepository.save(saved);
            if (ex instanceof BadRequestException bre) {
                throw bre;
            }
            throw new BadRequestException("AI question generation failed (uploaded documents preserved): " + ex.getMessage());
        }
    }

    private static String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() <= maxLen ? val : val.substring(0, maxLen);
    }

    @Transactional
    public QuestionDto.Response regenerateQuestion(Long questionId) {
        Question existing = questionService.findEntity(questionId);
        if (existing.getSourceType() == QuestionSourceType.PDF_EXTRACTED) {
            throw new BadRequestException(
                    "Extracted question-paper items cannot be rewritten by the AI generator. Edit them directly in Mode A."
            );
        }
        Long jobId = existing.getAiJobId();
        String sourceText = null;
        if (jobId != null) {
            String fullExtracted = studyMaterialRepository.findById(jobId).map(StudyMaterial::getExtractedText).orElse(null);
            sourceText = extractSourceSectionForQuestion(fullExtracted, existing.getSourceDocumentName(), existing.getSourceDocumentId());
        }
        if (sourceText == null || sourceText.isBlank()) {
            sourceText = existing.getQuestionText() + "\n" + (existing.getExplanation() != null ? existing.getExplanation() : "")
                    + "\n" + (existing.getExpectedAnswer() != null ? existing.getExpectedAnswer() : "");
        }
        List<String> exclude = jobId != null
                ? questionRepository.findByAiJobIdOrderByIdAsc(jobId).stream().map(Question::getQuestionText).toList()
                : List.of(existing.getQuestionText());

        Map<String, Object> aiResp = aiEngineClient.regenerateSingleQuestion(
                sourceText,
                existing.getSubject(),
                existing.getTopic(),
                existing.getDifficulty().name(),
                existing.getQuestionType().name(),
                existing.getMarks(),
                exclude
        );
        if (aiResp == null || !(aiResp.get("question") instanceof Map<?, ?> qMap)) {
            throw new BadRequestException("AI service did not return a replacement question.");
        }
        QuestionDto.CreateOrUpdateRequest req = mapToQuestionRequest(qMap, existing.getSubject());
        req.setApprovalStatus(existing.getApprovalStatus());
        String origDocId = existing.getSourceDocumentId();
        String origDocName = existing.getSourceDocumentName();
        String origDocTopic = existing.getSourceTopic();
        String origChunkRef = existing.getSourceChunkRef();
        QuestionDto.Response updated = questionService.update(questionId, req);
        questionRepository.findById(updated.getId()).ifPresent(q -> {
            q.setSourceDocumentId(origDocId);
            q.setSourceDocumentName(origDocName);
            q.setSourceTopic(origDocTopic);
            q.setSourceChunkRef(origChunkRef);
            questionRepository.save(q);
        });
        attachDiagramIfPresent(updated.getId(), qMap);
        return questionService.getById(updated.getId());
    }

    private static String extractSourceSectionForQuestion(String fullText, String docName, String docId) {
        if (fullText == null || fullText.isBlank()) return null;
        if (docName == null || docName.isBlank()) return fullText;
        String markerPrefix = "=== SOURCE: ";
        if (!fullText.contains(markerPrefix)) return fullText;
        String[] parts = fullText.split("(?==== SOURCE: )");
        for (String part : parts) {
            String headerEnd = part.contains("\n") ? part.substring(0, part.indexOf('\n')) : part;
            boolean idMatch = docId != null && !docId.isBlank() && headerEnd.contains("(" + docId + ")");
            boolean nameMatch = headerEnd.contains(docName);
            if (idMatch || nameMatch) {
                int nl = part.indexOf('\n');
                return nl >= 0 ? part.substring(nl + 1).trim() : part;
            }
        }
        return fullText;
    }

    @Transactional
    public QuestionDto.Response regenerateQuestionImage(Long questionId) {
        Question existing = questionService.findEntity(questionId);
        Map<String, Object> aiResp = aiEngineClient.generateQuestionDiagram(
                existing.getQuestionText(),
                existing.getSubject(),
                existing.getTopic(),
                true
        );
        if (aiResp == null || !(aiResp.get("generatedImage") instanceof Map<?, ?> imgMap)) {
            throw new BadRequestException("AI service did not return a diagram image.");
        }
        String b64 = asString(imgMap.get("base64"), null);
        if (b64 == null || b64.isBlank()) {
            throw new BadRequestException("AI service returned an empty diagram image.");
        }
        byte[] bytes = Base64.getDecoder().decode(b64);
        String filename = asString(imgMap.get("filename"), "ai_diagram.png");
        return questionService.attachGeneratedImage(questionId, bytes, filename);
    }

    private void attachDiagramIfPresent(Long questionId, Map<?, ?> qMap) {
        if (questionId == null || qMap == null) return;
        if (!(qMap.get("generatedImage") instanceof Map<?, ?> imgMap)) return;
        String b64 = asString(imgMap.get("base64"), null);
        if (b64 == null || b64.isBlank()) return;
        try {
            byte[] bytes = Base64.getDecoder().decode(b64);
            String filename = asString(imgMap.get("filename"), "ai_diagram.png");
            questionService.attachGeneratedImage(questionId, bytes, filename);
        } catch (Exception ignored) {
        }
    }

    public Map<String, Object> checkAiHealth() {
        return aiEngineClient.checkHealth();
    }

    @Transactional
    public StudyMaterialDto.Response submitGoogleDriveMaterial(StudyMaterialDto.GoogleDriveGenerateRequest req) {
        if (req.getGoogleDriveUrl() == null || !req.getGoogleDriveUrl().startsWith("http")) {
            throw new BadRequestException("A valid Google Drive URL is required.");
        }
        StudyMaterial sm = new StudyMaterial();
        sm.setTitle(req.getTitle() != null && !req.getTitle().isBlank() ? req.getTitle().trim() : "Google Drive Source");
        sm.setSubject(req.getSubject() != null && !req.getSubject().isBlank() ? req.getSubject().trim() : "General Placement");
        sm.setSourceType(StudyMaterialSourceType.GOOGLE_DRIVE);
        sm.setFileUrl(req.getGoogleDriveUrl().trim());
        sm.setRequestedQuantity(req.getRequestedQuantity() != null ? req.getRequestedQuantity() : 10);
        sm.setTargetDifficulty(req.getTargetDifficulty() != null ? req.getTargetDifficulty().toUpperCase() : "MIXED");
        sm.setExternalJobReference("AI-DRV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

        StudyMaterial saved = studyMaterialRepository.save(sm);
        boolean dispatched = aiEngineClient.dispatchQuestionGenerationJob(
                saved.getId(), saved.getSourceType().name(), saved.getFileUrl(),
                saved.getSubject(), saved.getRequestedQuantity(), saved.getTargetDifficulty()
        );
        saved.setAiJobStatus(dispatched ? AiJobStatus.PROCESSING : AiJobStatus.AWAITING_REVIEW);
        saved = studyMaterialRepository.save(saved);
        return toDto(saved);
    }

    @Transactional
    public StudyMaterialDto.Response ingestAiGeneratedQuestions(AiIntegrationDto.QuestionGenerationCallback callback) {
        StudyMaterial sm = studyMaterialRepository.findById(callback.getStudyMaterialId())
                .orElseThrow(() -> new ResourceNotFoundException("Study material job not found: " + callback.getStudyMaterialId()));
        if (callback.getExternalJobReference() != null) {
            sm.setExternalJobReference(callback.getExternalJobReference());
        }
        for (QuestionDto.CreateOrUpdateRequest qReq : callback.getQuestions()) {
            qReq.setSourceType(QuestionSourceType.AI_GENERATED);
            qReq.setApprovalStatus(ApprovalStatus.DRAFT);
            questionService.create(qReq, sm.getId());
        }
        sm.setAiJobStatus(AiJobStatus.COMPLETED);
        return toDto(studyMaterialRepository.save(sm));
    }

    private QuestionDto.CreateOrUpdateRequest mapToQuestionRequest(Map<?, ?> map, String fallbackSubject) {
        QuestionDto.CreateOrUpdateRequest req = new QuestionDto.CreateOrUpdateRequest();
        req.setSubject(asString(map.get("subject"), fallbackSubject));
        req.setTopic(asString(map.get("topic"), fallbackSubject));
        req.setDifficulty(parseEnum(DifficultyLevel.class, asString(map.get("difficulty"), "MEDIUM"), DifficultyLevel.MEDIUM));
        req.setQuestionType(parseEnum(QuestionType.class, asString(map.get("questionType"), "MCQ"), QuestionType.MCQ));
        req.setQuestionText(asString(map.get("questionText"), ""));
        req.setExplanation(asString(map.get("explanation"), null));
        Object marksObj = map.get("marks");
        req.setMarks(marksObj instanceof Number n ? Math.max(1, n.intValue()) : 2);
        if (map.get("correctBooleanAnswer") instanceof Boolean b) {
            req.setCorrectBooleanAnswer(b);
        }
        req.setExpectedAnswer(asString(map.get("expectedAnswer"), null));
        req.setMarkingRubric(asString(map.get("markingRubric"), null));
        req.setKeywords(asString(map.get("keywords"), null));
        req.setSourceType(QuestionSourceType.AI_GENERATED);
        req.setApprovalStatus(ApprovalStatus.DRAFT);

        List<QuestionDto.OptionItem> options = new ArrayList<>();
        if (map.get("options") instanceof List<?> rawOpts) {
            int idx = 0;
            for (Object o : rawOpts) {
                if (o instanceof Map<?, ?> om) {
                    QuestionDto.OptionItem item = new QuestionDto.OptionItem();
                    item.setOptionLabel(asString(om.get("optionLabel"), String.valueOf((char) ('A' + idx))));
                    item.setOptionText(asString(om.get("optionText"), ""));
                    item.setIsCorrect(Boolean.TRUE.equals(om.get("isCorrect")));
                    item.setSortOrder(om.get("sortOrder") instanceof Number sn ? sn.intValue() : idx);
                    options.add(item);
                    idx++;
                }
            }
        }
        req.setOptions(options);
        return req;
    }

    private static String asString(Object o, String fallback) {
        if (o == null) return fallback;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? fallback : s;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> cls, String raw, E fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Enum.valueOf(cls, raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    public StudyMaterialDto.Response toDto(StudyMaterial sm) {
        StudyMaterialDto.Response dto = new StudyMaterialDto.Response();
        dto.setId(sm.getId());
        dto.setTitle(sm.getTitle());
        dto.setSubject(sm.getSubject());
        dto.setSourceType(sm.getSourceType());
        dto.setFileUrl(sm.getFileUrl());
        dto.setOriginalFilename(sm.getOriginalFilename());
        dto.setRequestedQuantity(sm.getRequestedQuantity());
        dto.setTargetDifficulty(sm.getTargetDifficulty());
        dto.setAiJobStatus(sm.getAiJobStatus());
        dto.setExternalJobReference(sm.getExternalJobReference());
        dto.setFailureReason(sm.getFailureReason());
        dto.setCreatedAt(sm.getCreatedAt());
        if (sm.getDocumentsMetadataJson() != null && !sm.getDocumentsMetadataJson().isBlank()) {
            try {
                List<Map<String, Object>> docs = objectMapper.readValue(
                        sm.getDocumentsMetadataJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {}
                );
                dto.setDocuments(docs);
            } catch (Exception ignored) {
            }
        }
        List<Question> jobQuestions = new ArrayList<>(questionRepository.findByAiJobIdOrderByIdAsc(sm.getId()));
        jobQuestions.sort(Comparator
                .comparing((Question q) -> q.getQuestionOrder() != null ? q.getQuestionOrder() : Integer.MAX_VALUE)
                .thenComparing(Question::getId));
        Map<String, Integer> distSummary = new LinkedHashMap<>();
        for (Question q : jobQuestions) {
            if (q.getApprovalStatus() == ApprovalStatus.REJECTED) continue;
            if (q.getSourceDocumentName() != null && !q.getSourceDocumentName().isBlank()) {
                distSummary.merge(q.getSourceDocumentName(), 1, Integer::sum);
            }
        }
        dto.setDistributionSummary(distSummary);
        // Sync actual persisted question counts back into the documents metadata list so refresh/reopen is always exact
        if (dto.getDocuments() != null && !dto.getDocuments().isEmpty()) {
            List<Map<String, Object>> refreshedDocs = new ArrayList<>();
            for (Map<String, Object> dm : dto.getDocuments()) {
                Map<String, Object> copy = new LinkedHashMap<>(dm);
                Object fnameObj = copy.get("filename");
                if (fnameObj != null && !"FAILED".equalsIgnoreCase(String.valueOf(copy.get("status")))) {
                    copy.put("generatedQuestions", distSummary.getOrDefault(String.valueOf(fnameObj), 0));
                }
                refreshedDocs.add(copy);
            }
            dto.setDocuments(refreshedDocs);
        }
        dto.setDraftQuestions(jobQuestions.stream().map(questionService::toDto).toList());
        return dto;
    }
}

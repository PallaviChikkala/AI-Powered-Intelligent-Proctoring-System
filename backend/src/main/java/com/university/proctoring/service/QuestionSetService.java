package com.university.proctoring.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.dto.QuestionSetDto;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.QuestionSet;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.repository.QuestionSetRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class QuestionSetService {

    private static final Pattern GOOGLE_FORM_ID_PATTERN = Pattern.compile("/forms/d/(?:e/)?([a-zA-Z0-9_-]+)");
    private final QuestionSetRepository questionSetRepository;
    private final GoogleOAuthService googleOAuthService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public QuestionSetService(QuestionSetRepository questionSetRepository, GoogleOAuthService googleOAuthService) {
        this.questionSetRepository = questionSetRepository;
        this.googleOAuthService = googleOAuthService;
    }

    @Transactional(readOnly = true)
    public List<QuestionSetDto.SummaryResponse> listAll() {
        return questionSetRepository.findAllByOrderByUpdatedAtDesc().stream()
            .map(this::toSummary)
            .toList();
    }

    @Transactional(readOnly = true)
    public QuestionSetDto.DetailResponse getById(Long id) {
        QuestionSet qs = questionSetRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Question Paper not found: " + id));
        return toDetail(qs);
    }

    @Transactional
    public QuestionSetDto.DetailResponse create(QuestionSetDto.SaveRequest req) {
        QuestionSet qs = new QuestionSet();
        applyRequest(qs, req);
        return toDetail(questionSetRepository.save(qs));
    }

    @Transactional
    public QuestionSetDto.DetailResponse update(Long id, QuestionSetDto.SaveRequest req) {
        QuestionSet qs = questionSetRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Question Paper not found: " + id));
        applyRequest(qs, req);
        return toDetail(questionSetRepository.save(qs));
    }

    @Transactional
    public QuestionSetDto.SummaryResponse publish(Long id) {
        QuestionSet qs = questionSetRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Question Paper not found: " + id));
        qs.setStatus("PUBLISHED");
        qs.getQuestions().forEach(q -> q.setApprovalStatus(ApprovalStatus.APPROVED));
        return toSummary(questionSetRepository.save(qs));
    }

    @Transactional
    public QuestionSetDto.DetailResponse duplicate(Long id) {
        QuestionSet src = questionSetRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Question Paper not found: " + id));
        QuestionSet copy = new QuestionSet();
        copy.setTitle(src.getTitle() + " (Copy)");
        copy.setSubject(src.getSubject());
        copy.setTopic(src.getTopic());
        copy.setDescription(src.getDescription());
        copy.setInstructions(src.getInstructions());
        copy.setDifficulty(src.getDifficulty());
        copy.setDurationMinutes(src.getDurationMinutes());
        copy.setCreatedByName(src.getCreatedByName());
        copy.setStatus("DRAFT");

        int totalMarks = 0;
        for (Question sq : src.getQuestions()) {
            Question q = new Question();
            q.setQuestionSet(copy);
            q.setSubject(copy.getSubject());
            q.setTopic(copy.getTopic() != null && !copy.getTopic().isBlank() ? copy.getTopic() : copy.getSubject());
            q.setDifficulty(copy.getDifficulty());
            q.setQuestionType(sq.getQuestionType());
            q.setQuestionOrder(sq.getQuestionOrder());
            q.setQuestionText(sq.getQuestionText());
            q.setMarks(sq.getMarks());
            q.setExplanation(sq.getExplanation());
            q.setCorrectBooleanAnswer(sq.getCorrectBooleanAnswer());
            q.setExpectedAnswer(sq.getExpectedAnswer());
            q.setMarkingRubric(sq.getMarkingRubric());
            q.setKeywords(sq.getKeywords());
            q.setSourceType(sq.getSourceType());
            q.setApprovalStatus(ApprovalStatus.DRAFT);

            for (QuestionOption so : sq.getOptions()) {
                QuestionOption o = new QuestionOption();
                o.setQuestion(q);
                o.setOptionLabel(so.getOptionLabel());
                o.setOptionText(so.getOptionText());
                o.setIsCorrect(so.getIsCorrect());
                o.setSortOrder(so.getSortOrder());
                q.getOptions().add(o);
            }
            totalMarks += (q.getMarks() != null ? q.getMarks() : 1);
            copy.getQuestions().add(q);
        }
        copy.setTotalQuestions(copy.getQuestions().size());
        copy.setTotalMarks(totalMarks);
        return toDetail(questionSetRepository.save(copy));
    }

    @Transactional
    public void delete(Long id) {
        questionSetRepository.deleteById(id);
    }

    @Transactional
    public QuestionSetDto.GoogleFormsImportResponse importFromGoogleForms(QuestionSetDto.GoogleFormsImportRequest req) {
        Matcher matcher = GOOGLE_FORM_ID_PATTERN.matcher(req.formUrl().trim());
        if (!matcher.find()) {
            throw new IllegalArgumentException("Invalid Google Forms URL. Please provide a valid https://docs.google.com/forms/d/... link.");
        }
        String formId = matcher.group(1);
        String token = googleOAuthService.getValidAccessToken();

        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create("https://forms.googleapis.com/v1/forms/" + formId))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();

            HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new IllegalStateException(
                    "Access denied by Google Forms API (HTTP " + response.statusCode() + "). " +
                    "Ensure the connected Google account has permission to view this form."
                );
            }
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("Google Forms API returned HTTP " + response.statusCode() + ".");
            }

            JsonNode root = objectMapper.readTree(response.body());
            String formTitle = req.title() != null && !req.title().isBlank()
                ? req.title()
                : root.path("info").path("title").asText("Imported Google Form");

            List<QuestionSetDto.QuestionPayload> importedQuestions = new ArrayList<>();
            Set<String> supportedTypes = new LinkedHashSet<>();
            int manualReviewCount = 0;
            int order = 1;

            for (JsonNode item : root.path("items")) {
                JsonNode qItem = item.path("questionItem").path("question");
                if (qItem.isMissingNode()) continue;

                String qText = item.path("title").asText("Untitled Question");
                int points = qItem.path("grading").path("pointValue").asInt(1);
                if (points <= 0) points = 1;

                JsonNode choiceQ = qItem.path("choiceQuestion");
                if (!choiceQ.isMissingNode()) {
                    List<QuestionSetDto.OptionPayload> opts = new ArrayList<>();
                    Set<String> correctValues = new LinkedHashSet<>();
                    for (JsonNode ans : qItem.path("grading").path("correctAnswers").path("answers")) {
                        correctValues.add(ans.path("value").asText(""));
                    }

                    char label = 'A';
                    for (JsonNode opt : choiceQ.path("options")) {
                        String val = opt.path("value").asText("");
                        opts.add(new QuestionSetDto.OptionPayload(
                            null, String.valueOf(label++), val, correctValues.contains(val)
                        ));
                    }
                    if (correctValues.isEmpty()) manualReviewCount++;
                    supportedTypes.add("MULTIPLE_CHOICE");
                    importedQuestions.add(new QuestionSetDto.QuestionPayload(
                        null, QuestionType.MULTIPLE_CHOICE, order++, qText, points, null,
                        null, null, null, null, null, true, opts
                    ));
                } else {
                    manualReviewCount++;
                    supportedTypes.add("PARAGRAPH");
                    importedQuestions.add(new QuestionSetDto.QuestionPayload(
                        null, QuestionType.PARAGRAPH, order++, qText, points, null,
                        null, "", "Imported from Google Forms — add expected answer and rubric.", null, null, true, List.of()
                    ));
                }
            }

            QuestionSetDto.SaveRequest saveReq = new QuestionSetDto.SaveRequest(
                formTitle,
                req.subject(),
                req.subject(),
                "Imported from Google Forms (" + formId + ")",
                "Review imported questions and answer keys before publishing.",
                req.difficulty() != null ? req.difficulty() : DifficultyLevel.MEDIUM,
                45,
                "Placement Officer",
                "DRAFT",
                importedQuestions
            );
            QuestionSetDto.DetailResponse saved = create(saveReq);

            return new QuestionSetDto.GoogleFormsImportResponse(
                saved.id(),
                saved.title(),
                importedQuestions.size(),
                new ArrayList<>(supportedTypes),
                "DRAFT_PENDING_REVIEW",
                manualReviewCount,
                saved
            );
        } catch (IllegalStateException | IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to import from Google Forms: " + ex.getMessage(), ex);
        }
    }

    private void applyRequest(QuestionSet qs, QuestionSetDto.SaveRequest req) {
        qs.setTitle(req.title().trim());
        qs.setSubject(req.subject().trim());
        qs.setTopic(req.topic() != null && !req.topic().isBlank() ? req.topic().trim() : req.subject().trim());
        qs.setDescription(req.description());
        qs.setInstructions(req.instructions());
        qs.setDifficulty(req.difficulty() != null ? req.difficulty() : DifficultyLevel.MEDIUM);
        qs.setDurationMinutes(req.durationMinutes() != null ? req.durationMinutes() : 45);
        if (req.createdByName() != null && !req.createdByName().isBlank()) {
            qs.setCreatedByName(req.createdByName().trim());
        }
        qs.setStatus("PUBLISHED".equalsIgnoreCase(req.status()) ? "PUBLISHED" : "DRAFT");

        qs.getQuestions().clear();
        int totalMarks = 0;
        int idx = 1;
        if (req.questions() != null) {
            for (QuestionSetDto.QuestionPayload qp : req.questions()) {
                Question q = new Question();
                q.setQuestionSet(qs);
                q.setSubject(qs.getSubject());
                q.setTopic(qs.getTopic());
                q.setDifficulty(qs.getDifficulty());
                q.setQuestionType(qp.questionType() != null ? qp.questionType() : QuestionType.MCQ);
                q.setQuestionOrder(qp.questionOrder() != null ? qp.questionOrder() : idx);
                q.setQuestionText(qp.questionText());
                int marks = qp.marks() != null && qp.marks() > 0 ? qp.marks() : 1;
                q.setMarks(marks);
                q.setExplanation(qp.explanation());
                q.setCorrectBooleanAnswer(qp.correctBooleanAnswer());
                q.setExpectedAnswer(qp.expectedAnswer());
                q.setMarkingRubric(qp.markingRubric());
                q.setKeywords(qp.keywords());
                q.setConfigJson(qp.configJson());
                q.setRequiredQuestion(qp.requiredQuestion() != null ? qp.requiredQuestion() : true);
                q.setSourceType(QuestionSourceType.MANUAL);
                q.setApprovalStatus("PUBLISHED".equals(qs.getStatus()) ? ApprovalStatus.APPROVED : ApprovalStatus.DRAFT);

                boolean isOptionBased = q.getQuestionType() == QuestionType.MCQ
                    || q.getQuestionType() == QuestionType.MULTIPLE_CHOICE
                    || q.getQuestionType() == QuestionType.CHECKBOXES
                    || q.getQuestionType() == QuestionType.DROPDOWN;

                if (isOptionBased && qp.options() != null) {
                    int sort = 0;
                    for (QuestionSetDto.OptionPayload op : qp.options()) {
                        QuestionOption o = new QuestionOption();
                        o.setQuestion(q);
                        o.setOptionLabel(op.optionLabel());
                        o.setOptionText(op.optionText() != null ? op.optionText() : "");
                        o.setIsCorrect(Boolean.TRUE.equals(op.isCorrect()));
                        o.setSortOrder(sort++);
                        q.getOptions().add(o);
                    }
                } else if (q.getQuestionType() == QuestionType.TRUE_FALSE) {
                    QuestionOption tOpt = new QuestionOption();
                    tOpt.setQuestion(q);
                    tOpt.setOptionLabel("True");
                    tOpt.setOptionText("True");
                    tOpt.setIsCorrect(Boolean.TRUE.equals(qp.correctBooleanAnswer()));
                    tOpt.setSortOrder(0);
                    q.getOptions().add(tOpt);

                    QuestionOption fOpt = new QuestionOption();
                    fOpt.setQuestion(q);
                    fOpt.setOptionLabel("False");
                    fOpt.setOptionText("False");
                    fOpt.setIsCorrect(Boolean.FALSE.equals(qp.correctBooleanAnswer()));
                    fOpt.setSortOrder(1);
                    q.getOptions().add(fOpt);
                }

                totalMarks += marks;
                qs.getQuestions().add(q);
                idx++;
            }
        }
        qs.setTotalQuestions(qs.getQuestions().size());
        qs.setTotalMarks(totalMarks);
    }

    private QuestionSetDto.SummaryResponse toSummary(QuestionSet qs) {
        return new QuestionSetDto.SummaryResponse(
            qs.getId(),
            qs.getTitle(),
            qs.getSubject(),
            qs.getTopic(),
            qs.getDescription(),
            qs.getDifficulty(),
            qs.getDurationMinutes(),
            qs.getTotalQuestions(),
            qs.getTotalMarks(),
            qs.getCreatedByName(),
            qs.getStatus(),
            qs.getCreatedAt(),
            qs.getUpdatedAt()
        );
    }

    private QuestionSetDto.DetailResponse toDetail(QuestionSet qs) {
        List<QuestionSetDto.QuestionPayload> qPayloads = qs.getQuestions().stream()
            .map(q -> new QuestionSetDto.QuestionPayload(
                q.getId(),
                q.getQuestionType(),
                q.getQuestionOrder(),
                q.getQuestionText(),
                q.getMarks(),
                q.getExplanation(),
                q.getCorrectBooleanAnswer(),
                q.getExpectedAnswer(),
                q.getMarkingRubric(),
                q.getKeywords(),
                q.getConfigJson(),
                q.getRequiredQuestion(),
                q.getOptions().stream()
                    .map(o -> new QuestionSetDto.OptionPayload(o.getId(), o.getOptionLabel(), o.getOptionText(), o.getIsCorrect()))
                    .toList()
            ))
            .toList();

        return new QuestionSetDto.DetailResponse(
            qs.getId(),
            qs.getTitle(),
            qs.getSubject(),
            qs.getTopic(),
            qs.getDescription(),
            qs.getInstructions(),
            qs.getDifficulty(),
            qs.getDurationMinutes(),
            qs.getTotalQuestions(),
            qs.getTotalMarks(),
            qs.getCreatedByName(),
            qs.getStatus(),
            qs.getCreatedAt(),
            qs.getUpdatedAt(),
            qPayloads
        );
    }
}

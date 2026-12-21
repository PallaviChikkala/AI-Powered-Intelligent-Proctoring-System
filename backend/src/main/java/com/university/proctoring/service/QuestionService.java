package com.university.proctoring.service;

import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.QuestionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class QuestionService {

    private final QuestionRepository questionRepository;

    public QuestionService(QuestionRepository questionRepository) {
        this.questionRepository = questionRepository;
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
        validateOptions(req.getOptions());
        Question question = new Question();
        applyRequest(question, req);
        question.setAiJobId(aiJobId);
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public QuestionDto.Response update(Long id, QuestionDto.CreateOrUpdateRequest req) {
        validateOptions(req.getOptions());
        Question question = findEntity(id);
        applyRequest(question, req);
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public QuestionDto.Response updateApproval(Long id, ApprovalStatus status) {
        Question question = findEntity(id);
        question.setApprovalStatus(status);
        return toDto(questionRepository.save(question));
    }

    @Transactional
    public void delete(Long id) {
        Question question = findEntity(id);
        questionRepository.delete(question);
    }

    private void validateOptions(List<QuestionDto.OptionItem> options) {
        if (options == null || options.size() < 2) {
            throw new BadRequestException("Each question must contain at least 2 options.");
        }
        long correctCount = options.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
        if (correctCount == 0) {
            throw new BadRequestException("At least one option must be marked as correct.");
        }
    }

    private void applyRequest(Question q, QuestionDto.CreateOrUpdateRequest req) {
        q.setSubject(req.getSubject().trim());
        q.setTopic(req.getTopic().trim());
        q.setDifficulty(req.getDifficulty());
        q.setQuestionText(req.getQuestionText().trim());
        q.setExplanation(req.getExplanation() != null ? req.getExplanation().trim() : null);
        q.setMarks(req.getMarks());
        if (req.getSourceType() != null) q.setSourceType(req.getSourceType());
        if (req.getApprovalStatus() != null) q.setApprovalStatus(req.getApprovalStatus());

        q.getOptions().clear();
        int idx = 0;
        for (QuestionDto.OptionItem item : req.getOptions()) {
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

    public QuestionDto.Response toDto(Question q) {
        QuestionDto.Response dto = new QuestionDto.Response();
        dto.setId(q.getId());
        dto.setSubject(q.getSubject());
        dto.setTopic(q.getTopic());
        dto.setDifficulty(q.getDifficulty());
        dto.setQuestionText(q.getQuestionText());
        dto.setExplanation(q.getExplanation());
        dto.setMarks(q.getMarks());
        dto.setSourceType(q.getSourceType());
        dto.setApprovalStatus(q.getApprovalStatus());
        dto.setAiJobId(q.getAiJobId());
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

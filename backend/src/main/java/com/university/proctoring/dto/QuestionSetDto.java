package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionType;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDateTime;
import java.util.List;

public class QuestionSetDto {

    public record OptionPayload(
        Long id,
        String optionLabel,
        String optionText,
        Boolean isCorrect
    ) {}

    public record QuestionPayload(
        Long id,
        QuestionType questionType,
        Integer questionOrder,
        @NotBlank String questionText,
        Integer marks,
        String explanation,
        Boolean correctBooleanAnswer,
        String expectedAnswer,
        String markingRubric,
        String keywords,
        String configJson,
        Boolean requiredQuestion,
        List<OptionPayload> options
    ) {}

    public record SaveRequest(
        @NotBlank String title,
        @NotBlank String subject,
        String topic,
        String description,
        String instructions,
        DifficultyLevel difficulty,
        Integer durationMinutes,
        String createdByName,
        String status,
        List<QuestionPayload> questions
    ) {}

    public record SummaryResponse(
        Long id,
        String title,
        String subject,
        String topic,
        String description,
        DifficultyLevel difficulty,
        Integer durationMinutes,
        Integer totalQuestions,
        Integer totalMarks,
        String createdByName,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
    ) {}

    public record DetailResponse(
        Long id,
        String title,
        String subject,
        String topic,
        String description,
        String instructions,
        DifficultyLevel difficulty,
        Integer durationMinutes,
        Integer totalQuestions,
        Integer totalMarks,
        String createdByName,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<QuestionPayload> questions
    ) {}

    public record GoogleFormsImportRequest(
        @NotBlank String formUrl,
        String title,
        @NotBlank String subject,
        DifficultyLevel difficulty
    ) {}

    public record GoogleFormsImportResponse(
        Long questionSetId,
        String importedTitle,
        int importedCount,
        List<String> supportedTypes,
        String importStatus,
        int manualReviewRequiredCount,
        DetailResponse questionSet
    ) {}
}

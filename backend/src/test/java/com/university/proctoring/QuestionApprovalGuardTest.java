package com.university.proctoring;

import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.service.QuestionService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionApprovalGuardTest {

    private static QuestionOption opt(String label, String text, boolean correct, int order) {
        QuestionOption o = new QuestionOption();
        o.setOptionLabel(label);
        o.setOptionText(text);
        o.setIsCorrect(correct);
        o.setSortOrder(order);
        return o;
    }

    private static Question baseQuestion(QuestionType type, String topic, String stem, List<QuestionOption> opts) {
        Question q = new Question();
        q.setQuestionType(type);
        q.setSubject("Test");
        q.setTopic(topic);
        q.setQuestionText(stem);
        q.setMarks(2);
        q.getOptions().addAll(opts);
        return q;
    }

    @Test
    void approvesValidJkFlipFlopCheckboxSetACDOnly() {
        Question q595 = baseQuestion(
                QuestionType.CHECKBOXES,
                "JK Flip-Flop",
                "Which input-to-next-state mappings in the JK flip-flop characteristic table are TRUE? (Select all that apply.)",
                List.of(
                        opt("A", "J = 0, K = 0 gives Q(t + 1) = Q(t) (No change)", true, 0),
                        opt("B", "J = 1, K = 0 gives Q(t + 1) = 0 (Reset)", false, 1),
                        opt("C", "J = 0, K = 1 gives Q(t + 1) = 0 (Reset)", true, 2),
                        opt("D", "J = 1, K = 1 gives Q(t + 1) = Q'(t) (Complement)", true, 3)
                )
        );
        assertThat(QuestionService.validateForApproval(q595)).isNull();
    }

    @Test
    void rejectsIncorrectJkFlipFlopMappingMarkedCorrect() {
        Question badJk = baseQuestion(
                QuestionType.CHECKBOXES,
                "JK Flip-Flop",
                "Which input-to-next-state mappings in the JK flip-flop characteristic table are TRUE?",
                List.of(
                        opt("A", "J = 0, K = 0 gives Q(t + 1) = Q(t) (No change)", true, 0),
                        opt("B", "J = 1, K = 0 gives Q(t + 1) = 0 (Reset)", true, 1),
                        opt("C", "J = 0, K = 1 gives Q(t + 1) = 0 (Reset)", false, 2),
                        opt("D", "J = 1, K = 1 gives Q(t + 1) = Q'(t) (Complement)", true, 3)
                )
        );
        assertThat(QuestionService.validateForApproval(badJk))
                .isNotNull()
                .contains("JK flip-flop");
    }

    @Test
    void rejectsMcqWithMultipleCorrectAnswers() {
        Question badMcq = baseQuestion(
                QuestionType.MCQ,
                "Tree",
                "What is the maximum number of nodes across levels 0 through 3?",
                List.of(
                        opt("A", "15", true, 0),
                        opt("B", "16", true, 1),
                        opt("C", "7", false, 2),
                        opt("D", "31", false, 3)
                )
        );
        assertThat(QuestionService.validateForApproval(badMcq))
                .isNotNull()
                .contains("MCQ must have exactly 1 correct option");
    }

    @Test
    void rejectsTrueFalseWhenBooleanContradictsOptions() {
        Question badTf = baseQuestion(
                QuestionType.TRUE_FALSE,
                "Tree",
                "A binary tree with five levels (0-4, height = 4 edges) has at least 5 nodes.",
                List.of(
                        opt("True", "True", true, 0),
                        opt("False", "False", false, 1)
                )
        );
        badTf.setCorrectBooleanAnswer(false);
        assertThat(QuestionService.validateForApproval(badTf))
                .isNotNull()
                .contains("contradicts");
    }

    @Test
    void rejectsKclLabelAssignedToKvlDefinition() {
        Question badKcl = baseQuestion(
                QuestionType.CHECKBOXES,
                "Kirchhoff's Laws",
                "Which statements about Kirchhoff's laws are accurate?",
                List.of(
                        opt("A", "Kirchhoff Current Law holds that the sum of voltage increases around a closed loop equals voltage drops.", true, 0),
                        opt("B", "Kirchhoff Voltage Law holds that the sum of voltage increases around a closed loop equals voltage drops.", true, 1)
                )
        );
        assertThat(QuestionService.validateForApproval(badKcl))
                .isNotNull()
                .contains("KCL");
    }

    @Test
    void rejectsDuplicateOptionTexts() {
        Question dup = baseQuestion(
                QuestionType.MCQ,
                "Tree",
                "What is the maximum number of nodes across levels 0 through 3?",
                List.of(
                        opt("A", "15", true, 0),
                        opt("B", "15", false, 1),
                        opt("C", "7", false, 2)
                )
        );
        assertThat(QuestionService.validateForApproval(dup))
                .isNotNull()
                .contains("Duplicate option text");
    }
}

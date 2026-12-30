package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.AnswerEvaluationStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "student_answers", uniqueConstraints = {
    @UniqueConstraint(name = "uq_attempt_question_answer", columnNames = {"attempt_id", "question_id"})
})
public class StudentAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false)
    private ExamAttempt attempt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "selected_option_id")
    private QuestionOption selectedOption;

    @Column(name = "submitted_text_answer", columnDefinition = "TEXT")
    private String submittedTextAnswer;

    @Column(name = "submitted_boolean_answer")
    private Boolean submittedBooleanAnswer;

    @Column(name = "selected_option_ids_csv", length = 255)
    private String selectedOptionIdsCsv;

    @Column(name = "marks_awarded")
    private Integer marksAwarded;

    @Enumerated(EnumType.STRING)
    @Column(name = "evaluation_status", length = 24)
    private AnswerEvaluationStatus evaluationStatus = AnswerEvaluationStatus.PENDING;

    @Column(name = "evaluator_remarks", columnDefinition = "TEXT")
    private String evaluatorRemarks;

    @Column(name = "marked_for_review", nullable = false)
    private Boolean markedForReview = false;

    @Column(name = "client_updated_at_ms")
    private Long clientUpdatedAtMs;

    @Column(name = "answered_at", nullable = false)
    private LocalDateTime answeredAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.answeredAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public ExamAttempt getAttempt() { return attempt; }
    public void setAttempt(ExamAttempt attempt) { this.attempt = attempt; }
    public Question getQuestion() { return question; }
    public void setQuestion(Question question) { this.question = question; }
    public QuestionOption getSelectedOption() { return selectedOption; }
    public void setSelectedOption(QuestionOption selectedOption) { this.selectedOption = selectedOption; }
    public Boolean getMarkedForReview() { return markedForReview; }
    public void setMarkedForReview(Boolean markedForReview) { this.markedForReview = markedForReview; }
    public LocalDateTime getAnsweredAt() { return answeredAt; }
    public void setAnsweredAt(LocalDateTime answeredAt) { this.answeredAt = answeredAt; }
    public Long getClientUpdatedAtMs() { return clientUpdatedAtMs; }
    public void setClientUpdatedAtMs(Long clientUpdatedAtMs) { this.clientUpdatedAtMs = clientUpdatedAtMs; }
    public String getSubmittedTextAnswer() { return submittedTextAnswer; }
    public void setSubmittedTextAnswer(String submittedTextAnswer) { this.submittedTextAnswer = submittedTextAnswer; }
    public Boolean getSubmittedBooleanAnswer() { return submittedBooleanAnswer; }
    public void setSubmittedBooleanAnswer(Boolean submittedBooleanAnswer) { this.submittedBooleanAnswer = submittedBooleanAnswer; }
    public String getSelectedOptionIdsCsv() { return selectedOptionIdsCsv; }
    public void setSelectedOptionIdsCsv(String selectedOptionIdsCsv) { this.selectedOptionIdsCsv = selectedOptionIdsCsv; }
    public Integer getMarksAwarded() { return marksAwarded; }
    public void setMarksAwarded(Integer marksAwarded) { this.marksAwarded = marksAwarded; }
    public AnswerEvaluationStatus getEvaluationStatus() { return evaluationStatus; }
    public void setEvaluationStatus(AnswerEvaluationStatus evaluationStatus) { this.evaluationStatus = evaluationStatus; }
    public String getEvaluatorRemarks() { return evaluatorRemarks; }
    public void setEvaluatorRemarks(String evaluatorRemarks) { this.evaluatorRemarks = evaluatorRemarks; }
}

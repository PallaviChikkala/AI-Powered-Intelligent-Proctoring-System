package com.university.proctoring.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "exam_questions", uniqueConstraints = {
    @UniqueConstraint(name = "uq_exam_question", columnNames = {"examination_id", "question_id"})
})
public class ExamQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "examination_id", nullable = false)
    private Examination examination;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @Column(name = "question_order", nullable = false)
    private Integer questionOrder = 1;

    @Column(name = "marks_override")
    private Integer marksOverride;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
    public Question getQuestion() { return question; }
    public void setQuestion(Question question) { this.question = question; }
    public Integer getQuestionOrder() { return questionOrder; }
    public void setQuestionOrder(Integer questionOrder) { this.questionOrder = questionOrder; }
    public Integer getMarksOverride() { return marksOverride; }
    public void setMarksOverride(Integer marksOverride) { this.marksOverride = marksOverride; }
}

package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.ScreenShareStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "screen_share_sessions", indexes = {
    @Index(name = "idx_ss_student_exam", columnList = "student_id, examination_id"),
    @Index(name = "idx_ss_status_hb", columnList = "status, last_heartbeat_at")
})
public class ScreenShareSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_token", nullable = false, unique = true, length = 64)
    private String sessionToken;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attempt_id")
    private ExamAttempt attempt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "examination_id", nullable = false)
    private Examination examination;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ScreenShareStatus status = ScreenShareStatus.NOT_STARTED;

    @Column(name = "display_surface", length = 40)
    private String displaySurface = "monitor";

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "last_heartbeat_at")
    private LocalDateTime lastHeartbeatAt;

    @Column(name = "interrupted_at")
    private LocalDateTime interruptedAt;

    @Column(name = "recovered_at")
    private LocalDateTime recoveredAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "interruption_count", nullable = false)
    private Integer interruptionCount = 0;

    @Lob
    @Column(name = "history_json", columnDefinition = "TEXT")
    private String historyJson = "[]";

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSessionToken() { return sessionToken; }
    public void setSessionToken(String sessionToken) { this.sessionToken = sessionToken; }
    public ExamAttempt getAttempt() { return attempt; }
    public void setAttempt(ExamAttempt attempt) { this.attempt = attempt; }
    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
    public ScreenShareStatus getStatus() { return status; }
    public void setStatus(ScreenShareStatus status) { this.status = status; }
    public String getDisplaySurface() { return displaySurface; }
    public void setDisplaySurface(String displaySurface) { this.displaySurface = displaySurface; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(LocalDateTime lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public LocalDateTime getInterruptedAt() { return interruptedAt; }
    public void setInterruptedAt(LocalDateTime interruptedAt) { this.interruptedAt = interruptedAt; }
    public LocalDateTime getRecoveredAt() { return recoveredAt; }
    public void setRecoveredAt(LocalDateTime recoveredAt) { this.recoveredAt = recoveredAt; }
    public LocalDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(LocalDateTime endedAt) { this.endedAt = endedAt; }
    public Integer getInterruptionCount() { return interruptionCount; }
    public void setInterruptionCount(Integer interruptionCount) { this.interruptionCount = interruptionCount; }
    public String getHistoryJson() { return historyJson; }
    public void setHistoryJson(String historyJson) { this.historyJson = historyJson; }
}

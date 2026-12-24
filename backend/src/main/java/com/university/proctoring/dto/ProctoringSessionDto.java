package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.ScreenShareStatus;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public class ProctoringSessionDto {

    public record ScreenShareStartRequest(
        @NotNull Long examinationId,
        Long attemptId,
        String displaySurface
    ) {}

    public record ScreenShareHeartbeatRequest(
        boolean trackAlive,
        String displaySurface
    ) {}

    public record ScreenShareInterruptRequest(
        String reason,
        String eventSource
    ) {}

    public record ScreenShareStatusResponse(
        Long id,
        String sessionToken,
        Long examinationId,
        Long attemptId,
        Long studentId,
        ScreenShareStatus status,
        Integer interruptionCount,
        LocalDateTime startedAt,
        LocalDateTime lastHeartbeatAt,
        LocalDateTime interruptedAt,
        LocalDateTime recoveredAt,
        LocalDateTime endedAt,
        String historyJson,
        LocalDateTime serverTime
    ) {}

    public record TabSwitchReportRequest(
        Long attemptId,
        @NotNull Long examinationId,
        Long durationSeconds,
        String eventSource,
        Boolean incompleteClose,
        String description
    ) {}

    public record TabSwitchIncidentResponse(
        Long violationId,
        Long attemptId,
        Long examinationId,
        Long studentId,
        Integer incidentNumber,
        Long durationSeconds,
        LocalDateTime hiddenAt,
        LocalDateTime returnedAt,
        String eventSource,
        String policyAction,
        Boolean autoSubmitted,
        Integer totalTabSwitches,
        String description
    ) {}
}

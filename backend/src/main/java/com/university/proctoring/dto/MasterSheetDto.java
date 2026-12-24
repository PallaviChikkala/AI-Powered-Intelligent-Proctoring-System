package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class MasterSheetDto {

    public record RowValidationReport(
        int rowNumber,
        String serialNumber,
        String fullName,
        String studentCode,
        String email,
        String branch,
        String department,
        BigDecimal cgpa,
        Integer activeBacklogs,
        String backlogsHistory,
        String graduationBatch,
        String tenthScore,
        String twelfthScore,
        String gender,
        Boolean pwd,
        Map<String, String> extraAttributes,
        MasterSheetValidationStatus validationStatus,
        String validationMessage
    ) {}

    public record UploadReportResponse(
        Long batchId,
        String jobId,
        String batchName,
        String originalFilename,
        BatchStatus status,
        String processingStage,
        int processedRows,
        int progressPercent,
        String errorMessage,
        int totalRows,
        int validRows,
        int savedRows,
        int failedRows,
        int duplicateRows,
        int invalidRows,
        Map<String, Object> columnMapping,
        List<RowValidationReport> rowReports,
        LocalDateTime createdAt,
        LocalDateTime activatedAt
    ) {}

    public record BatchSummaryResponse(
        Long batchId,
        String jobId,
        String batchName,
        String originalFilename,
        BatchStatus status,
        String processingStage,
        int processedRows,
        int progressPercent,
        String errorMessage,
        int totalRows,
        int validRows,
        int savedRows,
        int failedRows,
        int duplicateRows,
        int invalidRows,
        Map<String, Object> columnMapping,
        String uploadedByEmail,
        LocalDateTime createdAt,
        LocalDateTime activatedAt
    ) {}

    public record JobStatusResponse(
        Long batchId,
        String jobId,
        String batchName,
        String originalFilename,
        BatchStatus status,
        String processingStage,
        int processedRows,
        int totalRows,
        int validRows,
        int savedRows,
        int failedRows,
        int duplicateRows,
        int invalidRows,
        int progressPercent,
        String errorMessage,
        boolean reusedExistingBatch,
        String fileSha256,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime activatedAt
    ) {}

    public record StudentDiffSample(
        String studentCode,
        String fullName,
        String email
    ) {}

    public record ReplacementPreviewResponse(
        BatchSummaryResponse currentActiveBatch,
        BatchSummaryResponse replacementBatch,
        int addedCount,
        int retainedCount,
        int removedCount,
        List<StudentDiffSample> addedSample,
        List<StudentDiffSample> retainedSample,
        List<StudentDiffSample> removedSample,
        boolean requiresPasswordConfirmation,
        String historicalDataNotice
    ) {}

    public record ActivateRequest(
        String officerPassword
    ) {}
}

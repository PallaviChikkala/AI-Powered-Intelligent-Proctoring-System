package com.university.proctoring.service;

import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.util.ReportExportUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ResultService {

    private final ExamResultRepository examResultRepository;
    private final ExamAttemptService examAttemptService;

    public ResultService(ExamResultRepository examResultRepository, ExamAttemptService examAttemptService) {
        this.examResultRepository = examResultRepository;
        this.examAttemptService = examAttemptService;
    }

    @Transactional(readOnly = true)
    public List<ResultDto.Response> getByStudent(Long studentId) {
        return examResultRepository.findByStudentIdWithDetails(studentId)
                .stream().map(examAttemptService::toResultDto).toList();
    }

    @Transactional(readOnly = true)
    public List<ResultDto.Response> getAll(Long examinationId) {
        return examResultRepository.findAllWithDetails(examinationId)
                .stream().map(examAttemptService::toResultDto).toList();
    }

    @Transactional
    public ResultDto.Response togglePublication(Long resultId, PublicationStatus status) {
        ExamResult result = examResultRepository.findById(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found: " + resultId));
        result.setPublicationStatus(status);
        if (status == PublicationStatus.PUBLISHED) {
            result.setPublishedAt(LocalDateTime.now());
        }
        return examAttemptService.toResultDto(examResultRepository.save(result));
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(Long examinationId) {
        return ReportExportUtil.resultsToCsv(getAll(examinationId));
    }

    @Transactional(readOnly = true)
    public byte[] exportPdf(Long examinationId) {
        String title = examinationId != null ? "Examination ID #" + examinationId : "All Placement Assessments";
        return ReportExportUtil.resultsToPdf(getAll(examinationId), title);
    }
}

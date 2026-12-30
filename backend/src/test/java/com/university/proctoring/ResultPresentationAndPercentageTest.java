package com.university.proctoring;

import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.service.ExamAttemptService;
import com.university.proctoring.util.ReportExportUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ResultPresentationAndPercentageTest {

    @Test
    void calculatesExactPercentageForFullPartialZeroAndCustomTotals() {
        assertEquals(new BigDecimal("100.00"), ExamAttemptService.calculatePercentage(4, 4));
        assertEquals(new BigDecimal("75.00"), ExamAttemptService.calculatePercentage(3, 4));
        assertEquals(new BigDecimal("0.00"), ExamAttemptService.calculatePercentage(0, 4));
        assertEquals(new BigDecimal("66.67"), ExamAttemptService.calculatePercentage(2, 3));
        assertEquals(new BigDecimal("85.00"), ExamAttemptService.calculatePercentage(17, 20));
        assertEquals(new BigDecimal("0.00"), ExamAttemptService.calculatePercentage(0, 0));
    }

    @Test
    void csvAndPdfExportsExcludePassFailLabelsAndIncludeMarksAndPercentage() {
        ResultDto.Response row = new ResultDto.Response();
        row.setId(101L);
        row.setStudentCode("240004");
        row.setStudentName("PALLAVI CHIKKALA");
        row.setDepartment("CSE");
        row.setBranch("CSE");
        row.setExamCode("EXAM-1");
        row.setExaminationTitle("Circuits Assessment");
        row.setTotalQuestions(4);
        row.setAnsweredQuestions(4);
        row.setCorrectAnswers(4);
        row.setObtainedMarks(4);
        row.setTotalMarks(4);
        row.setPercentage(ExamAttemptService.calculatePercentage(4, 4));
        row.setEvaluatedAt(LocalDateTime.of(2026, 12, 24, 10, 30));

        String csv = new String(ReportExportUtil.resultsToCsv(List.of(row)), StandardCharsets.UTF_8);
        assertFalse(csv.contains(",Status,"), "CSV header must not include Status column");
        assertFalse(csv.contains(",PASS,"), "CSV must not contain PASS label");
        assertFalse(csv.contains(",FAIL,"), "CSV must not contain FAIL label");
        assertTrue(csv.contains(",4,4,100.00%,"), "CSV must contain obtainedMarks, totalMarks, and exact percentage");

        byte[] pdf = ReportExportUtil.resultsToPdf(List.of(row), "Circuits Assessment");
        assertNotNull(pdf);
        assertTrue(pdf.length > 500, "PDF export should generate valid non-empty content");
    }
}

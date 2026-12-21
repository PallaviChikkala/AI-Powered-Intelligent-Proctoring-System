package com.university.proctoring.util;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.university.proctoring.dto.ResultDto;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class ReportExportUtil {

    private static final DateTimeFormatter DT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private ReportExportUtil() {}

    public static byte[] resultsToCsv(List<ResultDto.Response> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("Result ID,Student Code,Student Name,Department,Branch,Exam Code,Examination Title,Total Questions,Answered,Correct,Obtained Marks,Total Marks,Percentage,Status,Evaluated At\n");
        for (ResultDto.Response r : results) {
            sb.append(r.getId()).append(',')
              .append(csvEscape(r.getStudentCode())).append(',')
              .append(csvEscape(r.getStudentName())).append(',')
              .append(csvEscape(r.getDepartment())).append(',')
              .append(csvEscape(r.getBranch())).append(',')
              .append(csvEscape(r.getExamCode())).append(',')
              .append(csvEscape(r.getExaminationTitle())).append(',')
              .append(r.getTotalQuestions()).append(',')
              .append(r.getAnsweredQuestions()).append(',')
              .append(r.getCorrectAnswers()).append(',')
              .append(r.getObtainedMarks()).append(',')
              .append(r.getTotalMarks()).append(',')
              .append(r.getPercentage()).append(',')
              .append(Boolean.TRUE.equals(r.getPassed()) ? "PASS" : "FAIL").append(',')
              .append(r.getEvaluatedAt() != null ? csvEscape(r.getEvaluatedAt().format(DT_FORMAT)) : "")
              .append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] resultsToPdf(List<ResultDto.Response> results, String reportTitle) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate(), 32, 32, 36, 36);
        PdfWriter.getInstance(document, out);
        document.open();

        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, new Color(20, 45, 78));
        Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(80, 95, 110));
        Font cellHeaderFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(38, 52, 69));

        Paragraph title = new Paragraph("UNIVERSITY TRAINING & PLACEMENT CELL — EXAMINATION REPORT", headerFont);
        title.setSpacingAfter(4);
        document.add(title);

        Paragraph subtitle = new Paragraph(reportTitle + "  |  Total Records: " + results.size(), subFont);
        subtitle.setSpacingAfter(14);
        document.add(subtitle);

        PdfPTable table = new PdfPTable(8);
        table.setWidthPercentage(100);
        table.setWidths(new float[]{1.3f, 2.0f, 1.8f, 2.5f, 1.1f, 1.1f, 1.0f, 1.0f});

        String[] headers = {"Student ID", "Student Name", "Department", "Examination", "Score", "Percent", "Outcome", "Evaluated"};
        for (String h : headers) {
            PdfPCell cell = new PdfPCell(new Phrase(h, cellHeaderFont));
            cell.setBackgroundColor(new Color(20, 45, 78));
            cell.setPadding(6);
            cell.setHorizontalAlignment(Element.ALIGN_LEFT);
            table.addCell(cell);
        }

        for (ResultDto.Response r : results) {
            addCell(table, safe(r.getStudentCode()), cellFont);
            addCell(table, safe(r.getStudentName()), cellFont);
            addCell(table, safe(r.getDepartment()), cellFont);
            addCell(table, safe(r.getExaminationTitle()), cellFont);
            addCell(table, r.getObtainedMarks() + " / " + r.getTotalMarks(), cellFont);
            addCell(table, r.getPercentage() + "%", cellFont);
            addCell(table, Boolean.TRUE.equals(r.getPassed()) ? "PASS" : "FAIL", cellFont);
            addCell(table, r.getEvaluatedAt() != null ? r.getEvaluatedAt().format(DT_FORMAT) : "-", cellFont);
        }

        document.add(table);
        document.close();
        return out.toByteArray();
    }

    private static void addCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        cell.setBorderColor(new Color(220, 227, 235));
        table.addCell(cell);
    }

    private static String safe(String val) {
        return val != null ? val : "-";
    }

    private static String csvEscape(String val) {
        if (val == null) return "";
        String escaped = val.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}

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
        return resultsToCsv(results, "All Placement Assessments");
    }

    public static byte[] resultsToCsv(List<ResultDto.Response> results, String reportTitle) {
        String downloadDate = java.time.LocalDateTime.now().format(DT_FORMAT);
        StringBuilder sb = new StringBuilder();
        sb.append("Examination,").append(csvEscape(reportTitle)).append('\n');
        sb.append("Downloaded At,").append(csvEscape(downloadDate)).append('\n');
        sb.append("S.No.,Student Name,Roll Number,Branch,Examination Name,Exam Code,Marks Obtained,Maximum Marks,Percentage,Result Status,Submission Status,Evaluated At\n");
        int sno = 1;
        for (ResultDto.Response r : results) {
            sb.append(sno++).append(',')
              .append(csvEscape(r.getStudentName())).append(',')
              .append(csvEscape(r.getStudentCode())).append(',')
              .append(csvEscape(r.getBranch())).append(',')
              .append(csvEscape(r.getExaminationTitle())).append(',')
              .append(csvEscape(r.getExamCode())).append(',')
              .append(r.getObtainedMarks() != null ? r.getObtainedMarks() : "").append(',')
              .append(r.getTotalMarks() != null ? r.getTotalMarks() : "").append(',')
              .append(r.getPercentage() != null ? r.getPercentage() + "%" : "").append(',')
              .append(r.getPublicationStatus() != null ? csvEscape(r.getPublicationStatus().name()) : "").append(',')
              .append(r.getAttemptStatus() != null ? csvEscape(r.getAttemptStatus().name()) : "").append(',')
              .append(r.getEvaluatedAt() != null ? csvEscape(r.getEvaluatedAt().format(DT_FORMAT)) : "")
              .append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] resultsToPdf(List<ResultDto.Response> results, String reportTitle) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate(), 28, 28, 34, 34);
        PdfWriter.getInstance(document, out);
        document.open();

        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, new Color(20, 45, 78));
        Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(80, 95, 110));
        Font cellHeaderFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, new Color(38, 52, 69));

        Paragraph title = new Paragraph("UNIPROCTOR — EXAMINATION RESULTS REPORT", headerFont);
        title.setSpacingAfter(4);
        document.add(title);

        String downloadDate = java.time.LocalDateTime.now().format(DT_FORMAT);
        Paragraph subtitle = new Paragraph(
                reportTitle + "  |  Total Records: " + results.size() + "  |  Downloaded: " + downloadDate,
                subFont
        );
        subtitle.setSpacingAfter(12);
        document.add(subtitle);

        PdfPTable table = new PdfPTable(9);
        table.setWidthPercentage(100);
        table.setWidths(new float[]{0.6f, 2.1f, 1.3f, 1.2f, 2.4f, 1.2f, 1.0f, 1.2f, 1.3f});

        String[] headers = {"S.No.", "Student Name", "Roll No.", "Branch", "Examination", "Marks", "Pct.", "Result Status", "Submission"};
        for (String h : headers) {
            PdfPCell cell = new PdfPCell(new Phrase(h, cellHeaderFont));
            cell.setBackgroundColor(new Color(20, 45, 78));
            cell.setPadding(5);
            cell.setHorizontalAlignment(Element.ALIGN_LEFT);
            table.addCell(cell);
        }

        int sno = 1;
        for (ResultDto.Response r : results) {
            addCell(table, String.valueOf(sno++), cellFont);
            addCell(table, safe(r.getStudentName()), cellFont);
            addCell(table, safe(r.getStudentCode()), cellFont);
            addCell(table, safe(r.getBranch()), cellFont);
            addCell(table, safe(r.getExaminationTitle()), cellFont);
            addCell(table, (r.getObtainedMarks() != null ? r.getObtainedMarks() : 0) + " / " + (r.getTotalMarks() != null ? r.getTotalMarks() : 0), cellFont);
            addCell(table, r.getPercentage() != null ? r.getPercentage() + "%" : "-", cellFont);
            addCell(table, r.getPublicationStatus() != null ? r.getPublicationStatus().name() : "-", cellFont);
            addCell(table, r.getAttemptStatus() != null ? r.getAttemptStatus().name() : "-", cellFont);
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

package com.university.proctoring.util;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.university.proctoring.dto.ResultDto;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class ReportExportUtil {

    private static final DateTimeFormatter DT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final Color NAVY = new Color(20, 45, 78);
    private static final Color PRIMARY = new Color(30, 64, 175);
    private static final Color EMERALD = new Color(5, 150, 105);
    private static final Color TEAL = new Color(13, 148, 136);
    private static final Color AMBER = new Color(217, 119, 6);
    private static final Color ORANGE = new Color(234, 88, 12);
    private static final Color RED = new Color(220, 38, 38);
    private static final Color SLATE = new Color(71, 85, 105);
    private static final Color LIGHT_BG = new Color(241, 245, 249);
    private static final Color BORDER = new Color(203, 213, 225);

    private ReportExportUtil() {}

    public static byte[] resultsToCsv(List<ResultDto.Response> results) {
        return resultsToCsv(results, "All Placement Assessments");
    }

    public static byte[] resultsToCsv(List<ResultDto.Response> results, String reportTitle) {
        String downloadDate = LocalDateTime.now().format(DT_FORMAT);
        StringBuilder sb = new StringBuilder();
        sb.append("Platform,NEXA — NIT Andhra Pradesh (Examination and AI Monitoring Platform)\n");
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

    /**
     * Generates a professional multi-sheet Excel (.xlsx) workbook using Apache POI
     * from actual persisted and filtered analytics data.
     */
    public static byte[] analyticsToExcel(ResultDto.ExamAnalyticsResponse analytics, String filterSummary) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Font titleFont = wb.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 13);
            titleFont.setColor(IndexedColors.WHITE.getIndex());

            CellStyle titleStyle = wb.createCellStyle();
            titleStyle.setFont(titleFont);
            titleStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            titleStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            org.apache.poi.ss.usermodel.Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());

            CellStyle headerStyle = wb.createCellStyle();
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.ROYAL_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);
            headerStyle.setBorderBottom(BorderStyle.THIN);

            CellStyle boldStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font bf = wb.createFont();
            bf.setBold(true);
            boldStyle.setFont(bf);

            // Sheet 1: Student Results
            Sheet s1 = wb.createSheet("Student Results");
            int rIdx = 0;
            Row tr = s1.createRow(rIdx++);
            Cell tc = tr.createCell(0);
            tc.setCellValue("NEXA — NIT Andhra Pradesh | Examination and AI Monitoring Platform");
            tc.setCellStyle(titleStyle);

            Row mr1 = s1.createRow(rIdx++);
            mr1.createCell(0).setCellValue("Examination");
            mr1.createCell(1).setCellValue(safe(analytics.title()) + (analytics.examCode() != null ? " (" + analytics.examCode() + ")" : ""));
            mr1.createCell(3).setCellValue("Generated At");
            mr1.createCell(4).setCellValue(LocalDateTime.now().format(DT_FORMAT));

            Row mr2 = s1.createRow(rIdx++);
            mr2.createCell(0).setCellValue("Active Filters");
            mr2.createCell(1).setCellValue(safe(filterSummary));
            mr2.createCell(3).setCellValue("Total Marks / Pass Marks");
            mr2.createCell(4).setCellValue((analytics.totalMarks() != null ? analytics.totalMarks() : "-") + " / " + (analytics.passingMarks() != null ? analytics.passingMarks() : "-"));
            rIdx++;

            String[] h1 = {
                "S.No.", "Roll Number", "Student Name", "Department", "Branch", "Batch",
                "Exam Code", "Marks Obtained", "Total Marks", "Percentage", "Score Range",
                "Result Status", "Publication", "Evaluated At"
            };
            Row hr1 = s1.createRow(rIdx++);
            for (int c = 0; c < h1.length; c++) {
                Cell cell = hr1.createCell(c);
                cell.setCellValue(h1[c]);
                cell.setCellStyle(headerStyle);
            }
            int sno = 1;
            for (ResultDto.AnalyticsResultRow row : analytics.filteredResults()) {
                Row rr = s1.createRow(rIdx++);
                rr.createCell(0).setCellValue(sno++);
                rr.createCell(1).setCellValue(safe(row.studentCode()));
                rr.createCell(2).setCellValue(safe(row.studentName()));
                rr.createCell(3).setCellValue(safe(row.department()));
                rr.createCell(4).setCellValue(safe(row.branch()));
                rr.createCell(5).setCellValue(safe(row.batch()));
                rr.createCell(6).setCellValue(safe(row.examCode()));
                rr.createCell(7).setCellValue(row.obtainedMarks());
                rr.createCell(8).setCellValue(row.totalMarks());
                rr.createCell(9).setCellValue(String.format("%.2f%%", row.percentage()));
                rr.createCell(10).setCellValue(safe(row.scoreRange()));
                rr.createCell(11).setCellValue(row.passed() ? "PASS" : "FAIL");
                rr.createCell(12).setCellValue(safe(row.publicationStatus()));
                rr.createCell(13).setCellValue(row.evaluatedAt() != null ? row.evaluatedAt().format(DT_FORMAT) : "-");
            }
            for (int c = 0; c < h1.length; c++) s1.autoSizeColumn(c);

            // Sheet 2: Department-wise Score Distribution
            Sheet s2 = wb.createSheet("Department Distribution");
            Row hr2 = s2.createRow(0);
            String[] h2 = {"Department", "90-100%", "80-89.99%", "70-79.99%", "60-69.99%", "Below 60%", "Total"};
            for (int c = 0; c < h2.length; c++) {
                Cell cell = hr2.createCell(c);
                cell.setCellValue(h2[c]);
                cell.setCellStyle(headerStyle);
            }
            int dIdx = 1;
            for (ResultDto.DepartmentScoreBucket b : analytics.departmentBuckets()) {
                Row dr = s2.createRow(dIdx++);
                dr.createCell(0).setCellValue(b.department());
                dr.createCell(1).setCellValue(b.range90To100());
                dr.createCell(2).setCellValue(b.range80To89());
                dr.createCell(3).setCellValue(b.range70To79());
                dr.createCell(4).setCellValue(b.range60To69());
                dr.createCell(5).setCellValue(b.below60());
                dr.createCell(6).setCellValue(b.total());
            }
            if (analytics.overallBucket() != null) {
                ResultDto.DepartmentScoreBucket ob = analytics.overallBucket();
                Row totRow = s2.createRow(dIdx);
                Cell c0 = totRow.createCell(0);
                c0.setCellValue("OVERALL");
                c0.setCellStyle(boldStyle);
                totRow.createCell(1).setCellValue(ob.range90To100());
                totRow.createCell(2).setCellValue(ob.range80To89());
                totRow.createCell(3).setCellValue(ob.range70To79());
                totRow.createCell(4).setCellValue(ob.range60To69());
                totRow.createCell(5).setCellValue(ob.below60());
                totRow.createCell(6).setCellValue(ob.total());
            }
            for (int c = 0; c < h2.length; c++) s2.autoSizeColumn(c);

            // Sheet 3: Overall Analytics
            Sheet s3 = wb.createSheet("Overall Analytics");
            int aIdx = 0;
            String[][] kpis = {
                {"Eligible Students", String.valueOf(analytics.eligibleCount())},
                {"Attempted", String.valueOf(analytics.attemptedCount())},
                {"Completed / Submitted", String.valueOf(analytics.completedCount())},
                {"Auto-Submitted", String.valueOf(analytics.autoSubmittedCount())},
                {"Evaluated Results", String.valueOf(analytics.evaluatedCount())},
                {"Published Results", String.valueOf(analytics.publishedCount())},
                {"Pending Evaluations", String.valueOf(analytics.pendingEvaluationCount())},
                {"Unpublished (Evaluated)", String.valueOf(analytics.unpublishedCount())},
                {"Passed", String.valueOf(analytics.passedCount())},
                {"Failed", String.valueOf(analytics.failedCount())},
                {"Pass Rate", String.format("%.2f%%", analytics.passRate())},
                {"Fail Rate", String.format("%.2f%%", analytics.failRate())},
                {"Average Percentage", String.format("%.2f%%", analytics.averagePercentage())},
                {"Highest Percentage", String.format("%.2f%%", analytics.highestPercentage())},
                {"Lowest Percentage", String.format("%.2f%%", analytics.lowestPercentage())},
                {"Average Marks", analytics.averageMarks() != null ? String.format("%.2f", analytics.averageMarks()) : "Normalized (%)"},
                {"Highest Marks", analytics.highestMarks() != null ? String.valueOf(analytics.highestMarks()) : "Normalized (%)"},
                {"Lowest Marks", analytics.lowestMarks() != null ? String.valueOf(analytics.lowestMarks()) : "Normalized (%)"},
            };
            Row kh = s3.createRow(aIdx++);
            kh.createCell(0).setCellValue("Metric");
            kh.getCell(0).setCellStyle(headerStyle);
            kh.createCell(1).setCellValue("Value");
            kh.getCell(1).setCellStyle(headerStyle);
            for (String[] kv : kpis) {
                Row kr = s3.createRow(aIdx++);
                kr.createCell(0).setCellValue(kv[0]);
                kr.createCell(1).setCellValue(kv[1]);
            }
            aIdx++;
            String[] h3 = {"Department", "Appeared", "Passed", "Failed", "Pass Rate", "Avg %", "Highest Marks", "Highest %", "Lowest Marks", "Lowest %"};
            Row hr3 = s3.createRow(aIdx++);
            for (int c = 0; c < h3.length; c++) {
                Cell cell = hr3.createCell(c);
                cell.setCellValue(h3[c]);
                cell.setCellStyle(headerStyle);
            }
            for (ResultDto.DepartmentSummary ds : analytics.departmentSummaries()) {
                Row dr = s3.createRow(aIdx++);
                dr.createCell(0).setCellValue(ds.department());
                dr.createCell(1).setCellValue(ds.appearedCount());
                dr.createCell(2).setCellValue(ds.passedCount());
                dr.createCell(3).setCellValue(ds.failedCount());
                dr.createCell(4).setCellValue(String.format("%.2f%%", ds.passRate()));
                dr.createCell(5).setCellValue(String.format("%.2f%%", ds.averagePercentage()));
                dr.createCell(6).setCellValue(ds.highestMarks());
                dr.createCell(7).setCellValue(String.format("%.2f%%", ds.highestPercentage()));
                dr.createCell(8).setCellValue(ds.lowestMarks());
                dr.createCell(9).setCellValue(String.format("%.2f%%", ds.lowestPercentage()));
            }
            for (int c = 0; c < h3.length; c++) s3.autoSizeColumn(c);

            // Sheet 4: Examination Summary (per non-deleted examination included in this export)
            Sheet s4 = wb.createSheet("Examination Summary");
            Row hr4 = s4.createRow(0);
            String[] h4 = {"Exam Code", "Examination Title", "Evaluated", "Passed", "Failed", "Pass Rate", "Avg %", "90-100%", "80-89%", "70-79%", "60-69%", "Below 60%"};
            for (int c = 0; c < h4.length; c++) {
                Cell cell = hr4.createCell(c);
                cell.setCellValue(h4[c]);
                cell.setCellStyle(headerStyle);
            }
            java.util.Map<String, java.util.List<ResultDto.AnalyticsResultRow>> byExam = new java.util.TreeMap<>();
            for (ResultDto.AnalyticsResultRow rr : analytics.filteredResults()) {
                String key = safe(rr.examCode()) + "||" + safe(rr.examinationTitle());
                byExam.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(rr);
            }
            int eIdx = 1;
            for (java.util.Map.Entry<String, java.util.List<ResultDto.AnalyticsResultRow>> entry : byExam.entrySet()) {
                String[] parts = entry.getKey().split("\\|\\|", 2);
                java.util.List<ResultDto.AnalyticsResultRow> list = entry.getValue();
                int cnt = list.size();
                int pass = (int) list.stream().filter(ResultDto.AnalyticsResultRow::passed).count();
                double avg = cnt > 0 ? list.stream().mapToDouble(ResultDto.AnalyticsResultRow::percentage).sum() / cnt : 0.0;
                int b90 = 0, b80 = 0, b70 = 0, b60 = 0, bBel = 0;
                for (ResultDto.AnalyticsResultRow rr : list) {
                    switch (rr.scoreRange()) {
                        case "90-100" -> b90++;
                        case "80-89.99" -> b80++;
                        case "70-79.99" -> b70++;
                        case "60-69.99" -> b60++;
                        default -> bBel++;
                    }
                }
                Row er = s4.createRow(eIdx++);
                er.createCell(0).setCellValue(parts[0]);
                er.createCell(1).setCellValue(parts.length > 1 ? parts[1] : "");
                er.createCell(2).setCellValue(cnt);
                er.createCell(3).setCellValue(pass);
                er.createCell(4).setCellValue(cnt - pass);
                er.createCell(5).setCellValue(cnt > 0 ? String.format("%.2f%%", (pass * 100.0) / cnt) : "0.00%");
                er.createCell(6).setCellValue(String.format("%.2f%%", avg));
                er.createCell(7).setCellValue(b90);
                er.createCell(8).setCellValue(b80);
                er.createCell(9).setCellValue(b70);
                er.createCell(10).setCellValue(b60);
                er.createCell(11).setCellValue(bBel);
            }
            for (int c = 0; c < h4.length; c++) s4.autoSizeColumn(c);

            wb.write(out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate Excel analytics report: " + ex.getMessage(), ex);
        }
    }

    /**
     * Generates a branded NIT Andhra Pradesh PDF analytics report with embedded bar charts
     * built from actual backend examination results.
     */
    public static byte[] analyticsToPdf(ResultDto.ExamAnalyticsResponse analytics, String filterSummary) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document document = new Document(PageSize.A4.rotate(), 28, 28, 30, 30);
            PdfWriter.getInstance(document, out);
            document.open();

            Font instFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, PRIMARY);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, NAVY);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, SLATE);
            Font secFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, NAVY);
            Font kpiLabelFont = FontFactory.getFont(FontFactory.HELVETICA, 8, SLATE);
            Font kpiValFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13, NAVY);
            Font cellHeaderFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, new Color(38, 52, 69));

            document.add(new Paragraph("NIT ANDHRA PRADESH  •  EXAMINATION AND AI MONITORING PLATFORM", instFont));
            Paragraph title = new Paragraph("NEXA — EXAMINATION PERFORMANCE ANALYTICS REPORT", headerFont);
            title.setSpacingAfter(3);
            document.add(title);

            String genDate = LocalDateTime.now().format(DT_FORMAT);
            Paragraph meta = new Paragraph(
                    "Examination: " + safe(analytics.title())
                            + (analytics.examCode() != null ? " (" + analytics.examCode() + ")" : "")
                            + "   |   Filters: " + safe(filterSummary)
                            + "   |   Generated: " + genDate,
                    subFont
            );
            meta.setSpacingAfter(10);
            document.add(meta);

            // KPI Summary Strip
            PdfPTable kpiTbl = new PdfPTable(6);
            kpiTbl.setWidthPercentage(100);
            kpiTbl.setSpacingAfter(6);
            addKpiCell(kpiTbl, "Eligible / Attempted", analytics.eligibleCount() + " / " + analytics.attemptedCount(), kpiLabelFont, kpiValFont);
            addKpiCell(kpiTbl, "Completed (Auto)", analytics.completedCount() + " (" + analytics.autoSubmittedCount() + ")", kpiLabelFont, kpiValFont);
            addKpiCell(kpiTbl, "Evaluated / Published", analytics.evaluatedCount() + " / " + analytics.publishedCount(), kpiLabelFont, kpiValFont);
            addKpiCell(kpiTbl, "Pending Eval", String.valueOf(analytics.pendingEvaluationCount()), kpiLabelFont, kpiValFont);
            addKpiCell(kpiTbl, "Pass / Fail", analytics.passedCount() + " / " + analytics.failedCount(), kpiLabelFont, kpiValFont);
            addKpiCell(kpiTbl, "Avg / High / Low", String.format("%.1f%% / %.0f%% / %.0f%%", analytics.averagePercentage(), analytics.highestPercentage(), analytics.lowestPercentage()), kpiLabelFont, kpiValFont);
            document.add(kpiTbl);
            Paragraph rateNote = new Paragraph(
                    String.format("Pass Rate: %.2f%%   |   Fail Rate: %.2f%%   |   Unpublished Evaluated: %d",
                            analytics.passRate(), analytics.failRate(), analytics.unpublishedCount())
                    + (analytics.normalizedAcrossExams() ? "   |   Scores normalized to % across examinations with different maximum marks." : ""),
                    subFont
            );
            rateNote.setSpacingAfter(10);
            document.add(rateNote);

            // Embedded Charts Row (generated dynamically from actual DB data via Java2D)
            if (analytics.totalStudents() > 0) {
                PdfPTable chartTbl = new PdfPTable(2);
                chartTbl.setWidthPercentage(100);
                chartTbl.setSpacingAfter(12);

                byte[] deptChartPng = renderDepartmentAvgChart(analytics.departmentSummaries());
                Image img1 = Image.getInstance(deptChartPng);
                img1.scaleToFit(380, 195);
                PdfPCell cc1 = new PdfPCell(img1, false);
                cc1.setBorderColor(BORDER);
                cc1.setPadding(6);
                chartTbl.addCell(cc1);

                byte[] distChartPng = renderScoreDistributionChart(analytics.overallBucket());
                Image img2 = Image.getInstance(distChartPng);
                img2.scaleToFit(380, 195);
                PdfPCell cc2 = new PdfPCell(img2, false);
                cc2.setBorderColor(BORDER);
                cc2.setPadding(6);
                chartTbl.addCell(cc2);

                document.add(chartTbl);
            } else {
                Paragraph empty = new Paragraph("No evaluated examination results match the selected filters.", subFont);
                empty.setSpacingAfter(10);
                document.add(empty);
            }

            // Department Score Distribution Table
            Paragraph dHead = new Paragraph("Department-wise Score Distribution", secFont);
            dHead.setSpacingAfter(5);
            document.add(dHead);

            PdfPTable distTbl = new PdfPTable(7);
            distTbl.setWidthPercentage(100);
            distTbl.setSpacingAfter(12);
            for (String h : new String[]{"Department", "90-100%", "80-89.99%", "70-79.99%", "60-69.99%", "Below 60%", "Total"}) {
                PdfPCell cell = new PdfPCell(new Phrase(h, cellHeaderFont));
                cell.setBackgroundColor(NAVY);
                cell.setPadding(5);
                distTbl.addCell(cell);
            }
            for (ResultDto.DepartmentScoreBucket b : analytics.departmentBuckets()) {
                addCell(distTbl, b.department(), cellFont);
                addCell(distTbl, String.valueOf(b.range90To100()), cellFont);
                addCell(distTbl, String.valueOf(b.range80To89()), cellFont);
                addCell(distTbl, String.valueOf(b.range70To79()), cellFont);
                addCell(distTbl, String.valueOf(b.range60To69()), cellFont);
                addCell(distTbl, String.valueOf(b.below60()), cellFont);
                addCell(distTbl, String.valueOf(b.total()), cellFont);
            }
            document.add(distTbl);

            // Department Performance Summary Table
            Paragraph sHead = new Paragraph("Department Performance Summary", secFont);
            sHead.setSpacingAfter(5);
            document.add(sHead);

            PdfPTable sumTbl = new PdfPTable(8);
            sumTbl.setWidthPercentage(100);
            sumTbl.setSpacingAfter(12);
            for (String h : new String[]{"Department", "Appeared", "Passed", "Failed", "Pass Rate", "Average %", "Highest %", "Lowest %"}) {
                PdfPCell cell = new PdfPCell(new Phrase(h, cellHeaderFont));
                cell.setBackgroundColor(NAVY);
                cell.setPadding(5);
                sumTbl.addCell(cell);
            }
            for (ResultDto.DepartmentSummary ds : analytics.departmentSummaries()) {
                addCell(sumTbl, ds.department(), cellFont);
                addCell(sumTbl, String.valueOf(ds.appearedCount()), cellFont);
                addCell(sumTbl, String.valueOf(ds.passedCount()), cellFont);
                addCell(sumTbl, String.valueOf(ds.failedCount()), cellFont);
                addCell(sumTbl, String.format("%.1f%%", ds.passRate()), cellFont);
                addCell(sumTbl, String.format("%.1f%%", ds.averagePercentage()), cellFont);
                addCell(sumTbl, String.format("%.1f%%", ds.highestPercentage()), cellFont);
                addCell(sumTbl, String.format("%.1f%%", ds.lowestPercentage()), cellFont);
            }
            document.add(sumTbl);

            // Student Results Detail Table
            if (!analytics.filteredResults().isEmpty()) {
                document.newPage();
                Paragraph rHead = new Paragraph("Individual Student Results (" + analytics.filteredResults().size() + ")", secFont);
                rHead.setSpacingAfter(6);
                document.add(rHead);

                PdfPTable table = new PdfPTable(8);
                table.setWidthPercentage(100);
                table.setWidths(new float[]{0.6f, 1.3f, 2.2f, 1.4f, 1.2f, 1.0f, 1.1f, 1.1f});
                for (String h : new String[]{"S.No.", "Roll No.", "Student Name", "Department", "Marks", "Pct.", "Range", "Status"}) {
                    PdfPCell cell = new PdfPCell(new Phrase(h, cellHeaderFont));
                    cell.setBackgroundColor(NAVY);
                    cell.setPadding(5);
                    table.addCell(cell);
                }
                int sno = 1;
                for (ResultDto.AnalyticsResultRow r : analytics.filteredResults()) {
                    addCell(table, String.valueOf(sno++), cellFont);
                    addCell(table, safe(r.studentCode()), cellFont);
                    addCell(table, safe(r.studentName()), cellFont);
                    addCell(table, safe(r.department()), cellFont);
                    addCell(table, r.obtainedMarks() + " / " + r.totalMarks(), cellFont);
                    addCell(table, String.format("%.1f%%", r.percentage()), cellFont);
                    addCell(table, safe(r.scoreRange()), cellFont);
                    addCell(table, r.passed() ? "PASS" : "FAIL", cellFont);
                }
                document.add(table);
            }

            document.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate PDF analytics report: " + ex.getMessage(), ex);
        }
    }

    public static byte[] resultsToPdf(List<ResultDto.Response> results, String reportTitle) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate(), 28, 28, 34, 34);
        PdfWriter.getInstance(document, out);
        document.open();

        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, NAVY);
        Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, SLATE);
        Font cellHeaderFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, new Color(38, 52, 69));

        Font instFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, PRIMARY);
        document.add(new Paragraph("NIT ANDHRA PRADESH  •  EXAMINATION AND AI MONITORING PLATFORM", instFont));
        Paragraph title = new Paragraph("NEXA — EXAMINATION RESULTS REPORT", headerFont);
        title.setSpacingAfter(4);
        document.add(title);

        String downloadDate = LocalDateTime.now().format(DT_FORMAT);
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
            cell.setBackgroundColor(NAVY);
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

    private static byte[] renderDepartmentAvgChart(List<ResultDto.DepartmentSummary> summaries) throws Exception {
        int w = 720, h = 360;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        g.setColor(NAVY);
        g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 16));
        g.drawString("Average Score (%) by Department", 22, 28);

        int padL = 56, padR = 24, padT = 50, padB = 56;
        int cw = w - padL - padR, ch = h - padT - padB;
        g.setColor(BORDER);
        for (int p = 0; p <= 100; p += 25) {
            int y = padT + ch - (int) Math.round((p / 100.0) * ch);
            g.drawLine(padL, y, w - padR, y);
            g.setColor(SLATE);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 11));
            g.drawString(p + "%", 16, y + 4);
            g.setColor(BORDER);
        }

        int n = Math.max(1, summaries.size());
        int slot = cw / n;
        int barW = Math.min(68, Math.max(20, slot - 24));
        for (int i = 0; i < summaries.size(); i++) {
            ResultDto.DepartmentSummary ds = summaries.get(i);
            int bx = padL + i * slot + (slot - barW) / 2;
            int bh = (int) Math.round((Math.min(100.0, Math.max(0.0, ds.averagePercentage())) / 100.0) * ch);
            int by = padT + ch - bh;
            g.setColor(PRIMARY);
            g.fillRoundRect(bx, by, barW, bh, 6, 6);
            g.setColor(NAVY);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 11));
            g.drawString(String.format("%.1f%%", ds.averagePercentage()), bx + Math.max(0, (barW - 36) / 2), Math.max(padT + 12, by - 5));
            String label = ds.department().length() > 10 ? ds.department().substring(0, 10) : ds.department();
            g.setColor(SLATE);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 11));
            g.drawString(label, bx + Math.max(0, (barW - label.length() * 6) / 2), padT + ch + 20);
        }
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static byte[] renderScoreDistributionChart(ResultDto.DepartmentScoreBucket overall) throws Exception {
        int w = 720, h = 360;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        g.setColor(NAVY);
        g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 16));
        g.drawString("Overall Score Range Distribution", 22, 28);

        String[] labels = {"90-100%", "80-89.99%", "70-79.99%", "60-69.99%", "Below 60%"};
        int[] vals = overall != null
                ? new int[]{overall.range90To100(), overall.range80To89(), overall.range70To79(), overall.range60To69(), overall.below60()}
                : new int[]{0, 0, 0, 0, 0};
        Color[] colors = {EMERALD, TEAL, AMBER, ORANGE, RED};

        int maxVal = 1;
        for (int v : vals) if (v > maxVal) maxVal = v;

        int padL = 48, padR = 24, padT = 50, padB = 56;
        int cw = w - padL - padR, ch = h - padT - padB;
        int slot = cw / labels.length;
        int barW = Math.min(72, Math.max(24, slot - 28));
        g.setColor(BORDER);
        g.drawLine(padL, padT + ch, w - padR, padT + ch);

        for (int i = 0; i < labels.length; i++) {
            int bx = padL + i * slot + (slot - barW) / 2;
            int bh = (int) Math.round((vals[i] / (double) maxVal) * ch);
            int by = padT + ch - bh;
            g.setColor(colors[i]);
            g.fillRoundRect(bx, by, barW, bh, 6, 6);
            g.setColor(NAVY);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 12));
            g.drawString(String.valueOf(vals[i]), bx + barW / 2 - 4, Math.max(padT + 14, by - 6));
            g.setColor(SLATE);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 11));
            g.drawString(labels[i], bx + Math.max(0, (barW - labels[i].length() * 6) / 2), padT + ch + 20);
        }
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static void addKpiCell(PdfPTable tbl, String label, String val, Font lf, Font vf) {
        PdfPCell c = new PdfPCell();
        c.setBackgroundColor(LIGHT_BG);
        c.setBorderColor(BORDER);
        c.setPadding(7);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        Paragraph p1 = new Paragraph(label, lf);
        p1.setAlignment(Element.ALIGN_CENTER);
        Paragraph p2 = new Paragraph(val, vf);
        p2.setAlignment(Element.ALIGN_CENTER);
        c.addElement(p1);
        c.addElement(p2);
        tbl.addCell(c);
    }

    private static void addCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        cell.setBorderColor(new Color(220, 227, 235));
        table.addCell(cell);
    }

    private static String safe(String val) {
        return val != null && !val.isBlank() ? val : "-";
    }

    private static String csvEscape(String val) {
        if (val == null) return "";
        String escaped = val.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}

package com.university.proctoring.service;

import com.university.proctoring.exception.BadRequestException;
import org.apache.poi.ss.usermodel.*;

import java.util.*;

/**
 * Reusable dynamic header-normalization and alias-mapping utility for Master Sheet workbooks.
 *
 * Mandatory core identity fields (only these 3 are required):
 *   - name        (Name, Student Name, Candidate Name, Full Name, ...)
 *   - studentCode (Roll Number, Roll No, Roll No., ... — single authoritative student identifier)
 *   - email       (EMAIL, Email, Email ID, E-mail, Email Address, ...)
 *
 * Registration Number / Reg No / USN are NOT aliased to Roll Number; when present they are
 * preserved verbatim as additional optional columns in extraAttributesJson.
 * All other recognized fields are optional and nullable.
 * Any unrecognized columns are preserved verbatim in extraAttributes with original header names.
 */
public final class MasterSheetColumnMapper {

    public static final String FIELD_NAME = "name";
    public static final String FIELD_STUDENT_CODE = "studentCode";
    public static final String FIELD_EMAIL = "email";
    public static final String FIELD_COLLEGE_EMAIL = "collegeEmail";
    public static final String FIELD_PERSONAL_EMAIL = "personalEmail";

    public static final String FIELD_SERIAL_NUMBER = "serialNumber";
    public static final String FIELD_CGPA = "cgpa";
    public static final String FIELD_BRANCH = "branch";
    public static final String FIELD_DEPARTMENT = "department";
    public static final String FIELD_ACTIVE_BACKLOGS = "activeBacklogs";
    public static final String FIELD_BACKLOGS_HISTORY = "backlogsHistory";
    public static final String FIELD_GRADUATION_BATCH = "graduationBatch";
    public static final String FIELD_TENTH_SCORE = "tenthScore";
    public static final String FIELD_TWELFTH_SCORE = "twelfthScore";
    public static final String FIELD_GENDER = "gender";
    public static final String FIELD_PWD = "pwd";
    public static final String FIELD_PHONE = "phone";
    public static final String FIELD_YEAR_OF_STUDY = "yearOfStudy";

    private static final Set<String> REQUIRED_FIELDS = Set.of(FIELD_NAME, FIELD_STUDENT_CODE, FIELD_EMAIL, FIELD_COLLEGE_EMAIL);

    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
        Map.entry(FIELD_NAME, "Student Name"),
        Map.entry(FIELD_STUDENT_CODE, "Roll Number"),
        Map.entry(FIELD_EMAIL, "Email"),
        Map.entry(FIELD_COLLEGE_EMAIL, "College Email"),
        Map.entry(FIELD_PERSONAL_EMAIL, "Personal Email"),
        Map.entry(FIELD_SERIAL_NUMBER, "Serial Number"),
        Map.entry(FIELD_CGPA, "CGPA"),
        Map.entry(FIELD_BRANCH, "Branch"),
        Map.entry(FIELD_DEPARTMENT, "Department"),
        Map.entry(FIELD_ACTIVE_BACKLOGS, "Active Backlogs"),
        Map.entry(FIELD_BACKLOGS_HISTORY, "Backlogs History"),
        Map.entry(FIELD_GRADUATION_BATCH, "Graduation Batch"),
        Map.entry(FIELD_TENTH_SCORE, "10th Score"),
        Map.entry(FIELD_TWELFTH_SCORE, "12th Score"),
        Map.entry(FIELD_GENDER, "Gender"),
        Map.entry(FIELD_PWD, "PWD Status"),
        Map.entry(FIELD_PHONE, "Phone"),
        Map.entry(FIELD_YEAR_OF_STUDY, "Year of Study")
    );

    private static final Map<String, String> ALIAS_TO_CANONICAL = buildAliasLookup();

    private MasterSheetColumnMapper() {}

    public record ColumnMapping(
        int headerRowIndex,
        Map<String, Integer> fieldToColumnIndex,
        Map<String, String> coreColumns,
        Map<String, String> optionalColumns,
        List<String> extraColumns,
        List<String> allDetectedHeaders
    ) {
        public Integer getIndex(String canonicalField) {
            return fieldToColumnIndex.get(canonicalField);
        }

        public Map<String, Object> toMetadataMap() {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("coreColumns", coreColumns);
            meta.put("optionalColumns", optionalColumns);
            meta.put("extraColumns", extraColumns);
            meta.put("allDetectedHeaders", allDetectedHeaders);
            return meta;
        }
    }

    private static Map<String, String> buildAliasLookup() {
        Map<String, String> map = new HashMap<>();

        // Core mandatory identity fields
        register(map, FIELD_NAME,
            "name", "studentname", "candidatename", "fullname",
            "studentfullname", "candidatefullname",
            "nameinblockletters", "nameinblockletter", "nameincapitalletters",
            "nameincapitals", "candidatenameinblockletters", "studentnameinblockletters"
        );
        // Roll Number is the single authoritative student identifier.
        // Do NOT alias Registration Number / Reg No here so it is preserved cleanly as an optional extra column.
        register(map, FIELD_STUDENT_CODE,
            "rollno", "rollnumber", "rollnum", "roll",
            "studentrollno", "studentrollnumber", "universityrollno", "universityrollnumber"
        );
        register(map, FIELD_COLLEGE_EMAIL,
            "collegeemail", "collegeemailid", "collegeemailaddress", "collegemail",
            "officialemail", "officialemailid", "officialemailaddress",
            "institutionalemail", "institutionalemailid", "institutionalmail",
            "instituteemail", "instituteemailid", "institutemail",
            "universityemail", "universityemailid", "universitymail",
            "studentcollegeemail", "campusmail", "campusemail", "nitapemail", "schoolmail", "schoolmailid"
        );
        register(map, FIELD_PERSONAL_EMAIL,
            "personalemail", "personalemailid", "personalemailaddress", "personalmail",
            "alternateemail", "alternateemailid", "secondaryemail", "secondaryemailid",
            "privateemail", "homeemail", "otheremail", "gmail", "gmailid"
        );
        register(map, FIELD_EMAIL,
            "email", "emailid", "emailaddress", "studentemail", "mail", "mailid"
        );

        // Actual 11-column optional academic fields & common variations
        register(map, FIELD_SERIAL_NUMBER,
            "sno", "srno", "slno", "serialno", "serialnumber", "snum", "sr", "sl", "serial"
        );
        register(map, FIELD_CGPA,
            "cgpa", "gpa", "currentcgpa", "cumulativegpa", "overallcgpa", "grade", "cgpascore"
        );
        register(map, FIELD_BRANCH,
            "branch", "stream", "specialization", "major", "discipline", "branchname"
        );
        register(map, FIELD_DEPARTMENT,
            "department", "dept", "program", "programme", "course", "school", "deptname"
        );
        register(map, FIELD_ACTIVE_BACKLOGS,
            "activebacklogs", "activebacklog", "currentbacklogs", "currentbacklog",
            "standingarrears", "activearrears", "livebacklogs", "backlogs", "noofactivebacklogs"
        );
        register(map, FIELD_BACKLOGS_HISTORY,
            "backlogshistory", "backloghistory", "historyofbacklogs", "pastbacklogs",
            "totalbacklogs", "arrearshistory", "historyofarrears", "deadbacklogs", "previousbacklogs"
        );
        register(map, FIELD_GRADUATION_BATCH,
            "graduationbatch", "gradbatch", "passingyear", "passoutyear", "batch",
            "yearofpassing", "graduatingbatch", "graduationyear", "classof", "passoutbatch", "yop"
        );
        register(map, FIELD_TENTH_SCORE,
            "10thscore", "10th", "10thmarks", "10thpercentage", "10thpercent",
            "tenthscore", "tenthmarks", "tenthpercentage", "ssc", "sscscore",
            "sscpercentage", "class10", "class10score", "xscore", "xthscore", "10score", "matriculation"
        );
        register(map, FIELD_TWELFTH_SCORE,
            "12thscore", "12th", "12thmarks", "12thpercentage", "12thpercent",
            "twelfthscore", "twelfthmarks", "twelfthpercentage", "hsc", "hscscore",
            "hscpercentage", "class12", "class12score", "xiiscore", "xiithscore", "12score", "intermediate", "plus2"
        );

        // Additional optional recognized fields
        register(map, FIELD_GENDER, "gender", "sex");
        register(map, FIELD_PWD, "pwd", "pwdstatus", "ispwd", "personwithdisability", "disability", "physicallychallenged");
        register(map, FIELD_PHONE, "phone", "mobile", "phonenumber", "mobilenumber", "contact", "contactnumber", "whatsapp");
        register(map, FIELD_YEAR_OF_STUDY, "year", "yearofstudy", "studyyear", "academicyear", "currentyear");

        return Map.copyOf(map);
    }

    private static void register(Map<String, String> map, String canonical, String... normalizedAliases) {
        for (String alias : normalizedAliases) {
            map.put(alias, canonical);
        }
    }

    /**
     * Normalizes a raw Excel header label by trimming whitespace, ignoring capitalization,
     * and removing spaces, underscores, dots, hyphens, slashes, and other punctuation.
     */
    public static String normalizeHeader(String rawHeader) {
        if (rawHeader == null) return "";
        return rawHeader.trim()
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]", "");
    }

    public static String resolveCanonicalField(String rawHeader) {
        String norm = normalizeHeader(rawHeader);
        if (norm.isEmpty()) return null;
        return ALIAS_TO_CANONICAL.get(norm);
    }

    /**
     * Scans up to the first 15 rows and picks the best header row:
     * prefers the row matching the most required/known headers, falling back to first non-empty row.
     */
    public static int findHeaderRowIndex(Sheet sheet, DataFormatter formatter) {
        int start = Math.max(0, sheet.getFirstRowNum());
        int maxScan = Math.min(sheet.getLastRowNum(), start + 14);
        int bestIdx = -1;
        int bestCoreCount = -1;
        int bestTotalKnown = -1;
        int firstNonEmpty = -1;

        for (int r = start; r <= maxScan; r++) {
            Row row = sheet.getRow(r);
            if (isRowEmpty(row, formatter)) continue;
            if (firstNonEmpty < 0) firstNonEmpty = r;

            int coreCount = 0;
            int knownCount = 0;
            Set<String> seen = new HashSet<>();
            for (int c = 0; c < row.getLastCellNum(); c++) {
                Cell cell = row.getCell(c);
                if (cell == null) continue;
                String raw = formatter.formatCellValue(cell);
                String canonical = resolveCanonicalField(raw);
                if (canonical != null && seen.add(canonical)) {
                    knownCount++;
                    if (REQUIRED_FIELDS.contains(canonical)) {
                        coreCount++;
                    }
                }
            }
            if (coreCount > bestCoreCount || (coreCount == bestCoreCount && knownCount > bestTotalKnown)) {
                bestCoreCount = coreCount;
                bestTotalKnown = knownCount;
                bestIdx = r;
            }
        }
        return bestIdx >= 0 ? bestIdx : firstNonEmpty;
    }

    /**
     * Builds a validated ColumnMapping from the detected header row:
     * - Detects duplicate/conflicting mappings to the same core or recognized canonical field.
     * - Verifies all 3 mandatory core identity fields are present.
     * - Captures all extra/unrecognized column headers verbatim.
     */
    public static ColumnMapping mapHeaderRow(Row headerRow, int headerRowIndex, DataFormatter formatter) {
        Map<String, Integer> fieldToCol = new LinkedHashMap<>();
        Map<String, String> fieldToOriginalHeader = new LinkedHashMap<>();
        Map<String, String> coreColumns = new LinkedHashMap<>();
        Map<String, String> optionalColumns = new LinkedHashMap<>();
        List<String> extraColumns = new ArrayList<>();
        List<String> allDetectedHeaders = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();

        short lastCell = headerRow.getLastCellNum();
        for (int c = 0; c < lastCell; c++) {
            Cell cell = headerRow.getCell(c);
            if (cell == null) continue;
            String raw = formatter.formatCellValue(cell);
            String cleaned = raw != null ? raw.trim().replaceAll("\\s+", " ") : "";
            if (cleaned.isEmpty()) continue;

            allDetectedHeaders.add(cleaned);
            String canonical = resolveCanonicalField(cleaned);
            if (canonical != null) {
                if (fieldToCol.containsKey(canonical)) {
                    String existingHeader = fieldToOriginalHeader.get(canonical);
                    conflicts.add(
                        "Columns '" + existingHeader + "' and '" + cleaned + "' both map to "
                            + FIELD_LABELS.getOrDefault(canonical, canonical)
                    );
                } else {
                    fieldToCol.put(canonical, c);
                    fieldToOriginalHeader.put(canonical, cleaned);
                    if (REQUIRED_FIELDS.contains(canonical)) {
                        coreColumns.put(canonical, cleaned);
                    } else {
                        optionalColumns.put(canonical, cleaned);
                    }
                }
            } else {
                extraColumns.add(cleaned);
            }
        }

        if (!conflicts.isEmpty()) {
            throw new BadRequestException(
                "Conflicting duplicate column mappings detected in Master Sheet: "
                    + String.join("; ", conflicts)
                    + ". Remove or rename duplicate columns and re-upload."
            );
        }

        List<String> missing = new ArrayList<>();
        if (!fieldToCol.containsKey(FIELD_NAME)) {
            missing.add("Student Name (accepted: Name, Student Name, Candidate Name, Full Name)");
        }
        if (!fieldToCol.containsKey(FIELD_STUDENT_CODE)) {
            missing.add("Roll Number (accepted: Roll Number, Roll No, Roll No.)");
        }
        if (!fieldToCol.containsKey(FIELD_COLLEGE_EMAIL) && !fieldToCol.containsKey(FIELD_EMAIL)) {
            if (fieldToCol.containsKey(FIELD_PERSONAL_EMAIL)) {
                missing.add("College Email (only Personal Email was found; Personal Email cannot be used as the student login email)");
            } else {
                missing.add("College Email (accepted: College Email, Official Email, Institutional Email, University Email, or Email ID)");
            }
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException(
                "Missing mandatory identity column(s) in Master Sheet: " + String.join("; ", missing)
                    + ". Detected headers: " + (allDetectedHeaders.isEmpty() ? "(none)" : String.join(", ", allDetectedHeaders))
            );
        }

        return new ColumnMapping(headerRowIndex, fieldToCol, coreColumns, optionalColumns, extraColumns, allDetectedHeaders);
    }

    public static String readCell(Row row, ColumnMapping mapping, String canonicalField, DataFormatter formatter) {
        return readCell(row, mapping, canonicalField, formatter, null);
    }

    /**
     * Reads a cell value safely:
     * - For FORMULA cells, ALWAYS reads the evaluated/cached result (never raw formula text like `_xlfn.SEQUENCE(400)`).
     * - Falls back to FormulaEvaluator when a cached value is absent.
     * - Returns null if a formula cannot be evaluated cleanly.
     */
    public static String readCell(
            Row row,
            ColumnMapping mapping,
            String canonicalField,
            DataFormatter formatter,
            FormulaEvaluator evaluator
    ) {
        Integer idx = mapping.getIndex(canonicalField);
        if (idx == null || row == null) return null;
        return readCellValueSafely(row.getCell(idx), formatter, evaluator);
    }

    /**
     * Extracts the display string from any Apache POI cell without ever returning raw formula expressions.
     */
    public static String readCellValueSafely(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return null;
        }
        String val;
        if (cell.getCellType() == CellType.FORMULA) {
            val = readFormulaResultSafely(cell, formatter, evaluator);
        } else {
            val = formatter.formatCellValue(cell);
        }
        if (val == null) return null;
        String trimmed = val.trim();
        if (trimmed.isEmpty()) return null;
        // Defensive guard against any Excel formula literal leaking through
        if (isFormulaLike(trimmed)) return null;
        return trimmed;
    }

    private static String readFormulaResultSafely(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        // 1. Prefer Excel's own cached formula result (handles dynamic arrays like _xlfn.SEQUENCE(400))
        CellType cached = cell.getCachedFormulaResultType();
        if (cached == CellType.NUMERIC) {
            double num = cell.getNumericCellValue();
            if (DateUtil.isCellDateFormatted(cell)) {
                return formatter.formatCellValue(cell);
            }
            if (num == Math.rint(num) && !Double.isInfinite(num) && Math.abs(num) < 1e15) {
                return String.valueOf((long) num);
            }
            return java.math.BigDecimal.valueOf(num).stripTrailingZeros().toPlainString();
        }
        if (cached == CellType.STRING) {
            String s = cell.getStringCellValue();
            return (s != null && !s.isBlank() && !isFormulaLike(s)) ? s : null;
        }
        if (cached == CellType.BOOLEAN) {
            return String.valueOf(cell.getBooleanCellValue());
        }
        // 2. Fallback: evaluate with POI FormulaEvaluator if available
        if (evaluator != null) {
            try {
                CellValue cv = evaluator.evaluate(cell);
                if (cv != null) {
                    return switch (cv.getCellType()) {
                        case NUMERIC -> {
                            double num = cv.getNumberValue();
                            yield (num == Math.rint(num) && Math.abs(num) < 1e15)
                                ? String.valueOf((long) num)
                                : java.math.BigDecimal.valueOf(num).stripTrailingZeros().toPlainString();
                        }
                        case STRING -> cv.getStringValue();
                        case BOOLEAN -> String.valueOf(cv.getBooleanValue());
                        default -> null;
                    };
                }
            } catch (Exception ignored) {
                // Dynamic array formulas like _xlfn.SEQUENCE may not be supported by POI evaluator
            }
        }
        return null;
    }

    public static boolean isFormulaLike(String value) {
        if (value == null) return false;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("_XLFN.")
            || upper.startsWith("=SEQUENCE(")
            || upper.startsWith("SEQUENCE(")
            || (upper.startsWith("=") && upper.contains("(") && upper.contains(")"));
    }

    public static boolean isRowEmpty(Row row, DataFormatter formatter) {
        return isRowEmpty(row, formatter, null);
    }

    public static boolean isRowEmpty(Row row, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (row == null) return true;
        for (int c = row.getFirstCellNum(); c >= 0 && c < row.getLastCellNum(); c++) {
            Cell cell = row.getCell(c);
            if (cell != null && cell.getCellType() != CellType.BLANK) {
                String val = readCellValueSafely(cell, formatter, evaluator);
                if (val != null && !val.trim().isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }
}

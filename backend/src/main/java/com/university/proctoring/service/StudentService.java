package com.university.proctoring.service;

import com.university.proctoring.dto.StudentDto;
import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.Student;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.IdVerificationRepository;
import com.university.proctoring.repository.StudentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class StudentService {

    private final StudentRepository studentRepository;
    private final IdVerificationRepository idVerificationRepository;

    public StudentService(StudentRepository studentRepository, IdVerificationRepository idVerificationRepository) {
        this.studentRepository = studentRepository;
        this.idVerificationRepository = idVerificationRepository;
    }

    @Transactional(readOnly = true)
    public List<StudentDto.Response> search(String search, String department, Integer yearOfStudy, Boolean active) {
        String normalizedSearch = (search != null && !search.isBlank()) ? search.trim() : null;
        String normalizedDept = (department != null && !department.isBlank() && !"ALL".equalsIgnoreCase(department))
                ? department.trim() : null;
        return studentRepository.searchStudents(normalizedSearch, normalizedDept, yearOfStudy, active)
                .stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public StudentDto.Response getById(Long id) {
        return toDto(findEntity(id));
    }

    public Student findEntity(Long id) {
        return studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + id));
    }

    @Transactional
    public StudentDto.Response create(StudentDto.CreateOrUpdateRequest req) {
        if (studentRepository.existsByStudentCode(req.getStudentCode().trim())) {
            throw new ConflictException("Student code already exists: " + req.getStudentCode());
        }
        if (studentRepository.existsByEmail(req.getEmail().trim())) {
            throw new ConflictException("Email already exists: " + req.getEmail());
        }
        Student student = new Student();
        applyRequest(student, req);
        return toDto(studentRepository.save(student));
    }

    @Transactional
    public StudentDto.Response update(Long id, StudentDto.CreateOrUpdateRequest req) {
        Student student = findEntity(id);
        if (!student.getStudentCode().equalsIgnoreCase(req.getStudentCode().trim())
                && studentRepository.existsByStudentCode(req.getStudentCode().trim())) {
            throw new ConflictException("Student code already exists: " + req.getStudentCode());
        }
        if (!student.getEmail().equalsIgnoreCase(req.getEmail().trim())
                && studentRepository.existsByEmail(req.getEmail().trim())) {
            throw new ConflictException("Email already exists: " + req.getEmail());
        }
        applyRequest(student, req);
        return toDto(studentRepository.save(student));
    }

    @Transactional
    public StudentDto.Response setActiveStatus(Long id, boolean active) {
        Student student = findEntity(id);
        student.setActive(active);
        return toDto(studentRepository.save(student));
    }

    @Transactional
    public void delete(Long id) {
        Student student = findEntity(id);
        studentRepository.delete(student);
    }

    @Transactional
    public Map<String, Object> bulkImportCsv(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("CSV file is empty.");
        }
        int imported = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (line.isBlank()) continue;
                String[] parts = line.split(",");
                if (lineNum == 1 && parts[0].toLowerCase().contains("student")) {
                    continue; // header row
                }
                if (parts.length < 6) {
                    skipped++;
                    errors.add("Line " + lineNum + ": expected at least 6 columns (studentCode,fullName,email,department,branch,yearOfStudy[,phone,cgpa])");
                    continue;
                }
                String code = parts[0].trim();
                String name = parts[1].trim();
                String email = parts[2].trim();
                String dept = parts[3].trim();
                String branch = parts[4].trim();
                String yearStr = parts[5].trim();
                if (code.isEmpty() || name.isEmpty() || email.isEmpty()) {
                    skipped++;
                    errors.add("Line " + lineNum + ": missing required fields.");
                    continue;
                }
                if (studentRepository.existsByStudentCode(code) || studentRepository.existsByEmail(email)) {
                    skipped++;
                    errors.add("Line " + lineNum + ": duplicate code or email (" + code + ").");
                    continue;
                }
                Student s = new Student();
                s.setStudentCode(code);
                s.setFullName(name);
                s.setEmail(email);
                s.setDepartment(dept);
                s.setBranch(branch);
                s.setYearOfStudy(Integer.parseInt(yearStr));
                if (parts.length > 6 && !parts[6].trim().isEmpty()) {
                    s.setPhone(parts[6].trim());
                }
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    s.setCgpa(new BigDecimal(parts[7].trim()));
                }
                s.setActive(true);
                studentRepository.save(s);
                imported++;
            }
        } catch (Exception ex) {
            throw new BadRequestException("CSV import failed: " + ex.getMessage());
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("importedCount", imported);
        summary.put("skippedCount", skipped);
        summary.put("errors", errors);
        return summary;
    }

    private void applyRequest(Student s, StudentDto.CreateOrUpdateRequest req) {
        s.setStudentCode(req.getStudentCode().trim());
        s.setFullName(req.getFullName().trim());
        s.setEmail(req.getEmail().trim());
        s.setPhone(req.getPhone() != null ? req.getPhone().trim() : null);
        s.setDepartment(req.getDepartment().trim());
        s.setBranch(req.getBranch().trim());
        s.setYearOfStudy(req.getYearOfStudy());
        s.setCgpa(req.getCgpa());
        if (req.getActive() != null) {
            s.setActive(req.getActive());
        }
    }

    public StudentDto.Response toDto(Student s) {
        StudentDto.Response dto = new StudentDto.Response();
        dto.setId(s.getId());
        dto.setStudentCode(s.getStudentCode());
        dto.setFullName(s.getFullName());
        dto.setEmail(s.getEmail());
        dto.setPhone(s.getPhone());
        dto.setDepartment(s.getDepartment());
        dto.setBranch(s.getBranch());
        dto.setYearOfStudy(s.getYearOfStudy());
        dto.setCgpa(s.getCgpa());
        dto.setActive(s.getActive());
        dto.setCreatedAt(s.getCreatedAt());
        String latestStatus = idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(s.getId())
                .map(IdVerification::getStatus)
                .map(Enum::name)
                .orElse("NOT_SUBMITTED");
        dto.setLatestIdVerificationStatus(latestStatus);
        return dto;
    }
}

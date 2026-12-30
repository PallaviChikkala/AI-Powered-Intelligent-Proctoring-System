package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.MasterSheetService;
import com.university.proctoring.service.StudentPhotoService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/student-photos")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class StudentPhotoController {

    private final StudentPhotoService studentPhotoService;
    private final MasterSheetService masterSheetService;

    public StudentPhotoController(StudentPhotoService studentPhotoService, MasterSheetService masterSheetService) {
        this.studentPhotoService = studentPhotoService;
        this.masterSheetService = masterSheetService;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> getStatus(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @RequestParam(required = false) String search,
            @RequestParam(required = false, defaultValue = "ALL") String filter
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        return ApiResponse.ok(studentPhotoService.getPhotoStatusSummary(search, filter));
    }

    @PostMapping(value = "/bulk-upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> bulkUpload(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(defaultValue = "false") boolean overwrite
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        return ApiResponse.ok("Student photographs processed", studentPhotoService.bulkUploadPhotos(files, overwrite));
    }

    @PutMapping(value = "/{studentCode}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadOrReplace(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @PathVariable String studentCode,
            @RequestParam("file") MultipartFile file
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        return ApiResponse.ok("Student photograph saved", studentPhotoService.uploadOrReplaceSingle(studentCode, file));
    }

    @DeleteMapping("/{studentCode}")
    public ApiResponse<Void> delete(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @PathVariable String studentCode
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        studentPhotoService.deletePhoto(studentCode);
        return ApiResponse.ok("Student photograph removed", null);
    }

    @GetMapping("/{studentCode}/image")
    public ResponseEntity<byte[]> getPhotoImage(@PathVariable String studentCode) {
        StudentPhotoService.LoadedPhoto loaded = studentPhotoService.loadPhotoForOfficer(studentCode);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .contentType(MediaType.parseMediaType(loaded.contentType()))
                .body(loaded.bytes());
    }
}

package com.university.proctoring.controller;

import com.university.proctoring.dto.AdminDto;
import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.DashboardDto;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.DashboardService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.IntStream;

@RestController
@RequestMapping("/api/admin")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class AdminController {

    private final DashboardService dashboardService;
    private final AdminRepository adminRepository;

    public AdminController(DashboardService dashboardService, AdminRepository adminRepository) {
        this.dashboardService = dashboardService;
        this.adminRepository = adminRepository;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<DashboardDto.AdminSummary>> getDashboard() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(dashboardService.getAdminSummary()));
    }

    @GetMapping("/officers")
    public ApiResponse<List<AdminDto.OfficerResponse>> listOfficers() {
        List<Admin> admins = adminRepository.findAllByOrderByIdAsc();
        List<AdminDto.OfficerResponse> officers = IntStream.range(0, admins.size())
            .mapToObj(i -> {
                Admin a = admins.get(i);
                return new AdminDto.OfficerResponse(
                    i + 1,
                    a.getId(),
                    a.getFullName(),
                    a.getEmail(),
                    a.getDesignation(),
                    a.getDepartment(),
                    a.getActive(),
                    a.getRoleCode(),
                    a.getCreatedAt(),
                    a.getUpdatedAt()
                );
            })
            .toList();
        return ApiResponse.ok(officers);
    }
}

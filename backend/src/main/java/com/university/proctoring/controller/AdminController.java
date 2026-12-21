package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.DashboardDto;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.DashboardService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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
    public ApiResponse<DashboardDto.AdminSummary> getDashboard() {
        return ApiResponse.ok(dashboardService.getAdminSummary());
    }

    @GetMapping("/officers")
    public ApiResponse<List<Admin>> listOfficers() {
        return ApiResponse.ok(adminRepository.findAll());
    }
}

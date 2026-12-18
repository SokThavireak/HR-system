package com.hrms.controller;

import com.hrms.dto.DepartmentResponse;
import com.hrms.entity.Department;
import com.hrms.entity.User;
import com.hrms.repository.DepartmentRepository;
import com.hrms.service.SiteAccess;
import com.hrms.service.ActivityLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin/departments")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminDepartmentController {

    private final DepartmentRepository deptRepo;
    private final SiteAccess access;
    private final ActivityLogService activityLogService;

    @HrRead
    @GetMapping
    public Page<DepartmentResponse> getAll(@RequestParam(required = false) String search, Pageable page) {
        return deptRepo.findByWorksiteIdAndNameContainingIgnoreCase(access.hrSite().getId(),
            search == null ? "" : search.trim(), page).map(DepartmentResponse::from);
    }

    @HrRead
    @GetMapping("/list")
    public List<DepartmentResponse> listAll() {
        return deptRepo.findByWorksiteId(access.hrSite().getId()).stream()
            .map(DepartmentResponse::from)
            .collect(Collectors.toList());
    }

    @HrRead
    @GetMapping("/{id}")
    public DepartmentResponse getById(@PathVariable Long id) {
        return DepartmentResponse.from(
            deptRepo.findByIdAndWorksiteId(id, access.hrSite().getId()).orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Department unavailable")));
    }

    @PostMapping
    public DepartmentResponse create(@RequestBody DepartmentRequest req) {
        Long site = access.hrSite().getId();
        if (deptRepo.existsByWorksiteIdAndName(site, req.getName()))
            throw new RuntimeException("Department already exists");
        Department dept = Department.builder().worksiteId(site)
            .name(req.getName())
            .description(req.getDescription())
            .build();
        if (req.getHeadUserId() != null) {
            User head = access.employee(req.getHeadUserId());
            dept.setHead(head);
        }
        Department saved = deptRepo.save(dept);
        activityLogService.log("Department " + saved.getName() + " created", "DEPARTMENT");
        return DepartmentResponse.from(saved);
    }

    @PutMapping("/{id}")
    public DepartmentResponse update(@PathVariable Long id, @RequestBody DepartmentRequest req) {
        Department dept = deptRepo.findByIdAndWorksiteId(id, access.hrSite().getId()).orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Department unavailable"));
        if (req.getName() != null) dept.setName(req.getName());
        if (req.getDescription() != null) dept.setDescription(req.getDescription());
        if (req.getHeadUserId() != null) {
            User head = access.employee(req.getHeadUserId());
            dept.setHead(head);
        }
        Department saved = deptRepo.save(dept);
        activityLogService.log("Department " + saved.getName() + " updated", "DEPARTMENT");
        return DepartmentResponse.from(saved);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        Department dept = deptRepo.findByIdAndWorksiteId(id, access.hrSite().getId()).orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Department unavailable"));
        deptRepo.deleteById(id);
        activityLogService.log("Department " + dept.getName() + " deleted", "DEPARTMENT");
    }

    @lombok.Data
    public static class DepartmentRequest {
        private String name;
        private String description;
        private Long headUserId;
    }
}

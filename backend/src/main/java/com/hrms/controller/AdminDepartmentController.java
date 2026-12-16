package com.hrms.controller;

import com.hrms.dto.DepartmentResponse;
import com.hrms.entity.Department;
import com.hrms.entity.User;
import com.hrms.repository.DepartmentRepository;
import com.hrms.repository.UserRepository;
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
@PreAuthorize("hasRole('HR_ADMIN')")
@RequiredArgsConstructor
public class AdminDepartmentController {

    private final DepartmentRepository deptRepo;
    private final UserRepository userRepo;
    private final ActivityLogService activityLogService;

    @GetMapping
    public Page<DepartmentResponse> getAll(@RequestParam(required = false) String search, Pageable page) {
        Page<Department> result = (search != null && !search.isBlank())
            ? deptRepo.findByNameContainingIgnoreCase(search, page)
            : deptRepo.findAll(page);
        return result.map(DepartmentResponse::from);
    }

    @GetMapping("/list")
    public List<DepartmentResponse> listAll() {
        return deptRepo.findAll().stream()
            .map(DepartmentResponse::from)
            .collect(Collectors.toList());
    }

    @GetMapping("/{id}")
    public DepartmentResponse getById(@PathVariable Long id) {
        return DepartmentResponse.from(
            deptRepo.findById(id).orElseThrow(() -> new RuntimeException("Department not found")));
    }

    @PostMapping
    public DepartmentResponse create(@RequestBody DepartmentRequest req) {
        if (deptRepo.existsByName(req.getName()))
            throw new RuntimeException("Department already exists");
        Department dept = Department.builder()
            .name(req.getName())
            .description(req.getDescription())
            .build();
        if (req.getHeadUserId() != null) {
            User head = userRepo.findById(req.getHeadUserId()).orElseThrow(() -> new RuntimeException("User not found"));
            dept.setHead(head);
        }
        Department saved = deptRepo.save(dept);
        activityLogService.log("Department " + saved.getName() + " created", "DEPARTMENT");
        return DepartmentResponse.from(saved);
    }

    @PutMapping("/{id}")
    public DepartmentResponse update(@PathVariable Long id, @RequestBody DepartmentRequest req) {
        Department dept = deptRepo.findById(id).orElseThrow(() -> new RuntimeException("Department not found"));
        if (req.getName() != null) dept.setName(req.getName());
        if (req.getDescription() != null) dept.setDescription(req.getDescription());
        if (req.getHeadUserId() != null) {
            User head = userRepo.findById(req.getHeadUserId()).orElseThrow(() -> new RuntimeException("User not found"));
            dept.setHead(head);
        }
        Department saved = deptRepo.save(dept);
        activityLogService.log("Department " + saved.getName() + " updated", "DEPARTMENT");
        return DepartmentResponse.from(saved);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        Department dept = deptRepo.findById(id).orElseThrow(() -> new RuntimeException("Department not found"));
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

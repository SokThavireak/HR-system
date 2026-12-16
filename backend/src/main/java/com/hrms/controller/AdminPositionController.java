package com.hrms.controller;

import com.hrms.dto.PositionResponse;
import com.hrms.entity.Department;
import com.hrms.entity.Position;
import com.hrms.repository.DepartmentRepository;
import com.hrms.repository.PositionRepository;
import com.hrms.service.ActivityLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin/positions")
@PreAuthorize("hasRole('HR_ADMIN')")
@RequiredArgsConstructor
public class AdminPositionController {

    private final PositionRepository posRepo;
    private final DepartmentRepository deptRepo;
    private final ActivityLogService activityLogService;

    @GetMapping
    public Page<PositionResponse> getAll(@RequestParam(required = false) Long departmentId, Pageable page) {
        Page<Position> result = (departmentId != null)
            ? posRepo.findByDepartmentId(departmentId, page)
            : posRepo.findAll(page);
        return result.map(PositionResponse::from);
    }

    @GetMapping("/list")
    public List<PositionResponse> listAll(@RequestParam(required = false) Long departmentId) {
        List<Position> result = (departmentId != null)
            ? posRepo.findByDepartmentId(departmentId)
            : posRepo.findAll();
        return result.stream().map(PositionResponse::from).collect(Collectors.toList());
    }

    @GetMapping("/{id}")
    public PositionResponse getById(@PathVariable Long id) {
        return PositionResponse.from(
            posRepo.findById(id).orElseThrow(() -> new RuntimeException("Position not found")));
    }

    @PostMapping
    public PositionResponse create(@RequestBody PositionRequest req) {
        Department dept = deptRepo.findById(req.getDepartmentId())
            .orElseThrow(() -> new RuntimeException("Department not found"));
        if (posRepo.existsByTitleAndDepartmentId(req.getTitle(), req.getDepartmentId()))
            throw new RuntimeException("Position already exists in this department");
        Position pos = Position.builder()
            .title(req.getTitle())
            .description(req.getDescription())
            .department(dept)
            .minSalary(req.getMinSalary() != null ? new BigDecimal(req.getMinSalary()) : null)
            .maxSalary(req.getMaxSalary() != null ? new BigDecimal(req.getMaxSalary()) : null)
            .build();
        Position saved = posRepo.save(pos);
        activityLogService.log("Position " + saved.getTitle() + " created in " + dept.getName(), "POSITION");
        return PositionResponse.from(saved);
    }

    @PutMapping("/{id}")
    public PositionResponse update(@PathVariable Long id, @RequestBody PositionRequest req) {
        Position pos = posRepo.findById(id).orElseThrow(() -> new RuntimeException("Position not found"));
        if (req.getTitle() != null) pos.setTitle(req.getTitle());
        if (req.getDescription() != null) pos.setDescription(req.getDescription());
        if (req.getDepartmentId() != null) {
            Department dept = deptRepo.findById(req.getDepartmentId())
                .orElseThrow(() -> new RuntimeException("Department not found"));
            pos.setDepartment(dept);
        }
        if (req.getMinSalary() != null) pos.setMinSalary(new BigDecimal(req.getMinSalary()));
        if (req.getMaxSalary() != null) pos.setMaxSalary(new BigDecimal(req.getMaxSalary()));
        Position saved = posRepo.save(pos);
        activityLogService.log("Position " + saved.getTitle() + " updated", "POSITION");
        return PositionResponse.from(saved);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        Position pos = posRepo.findById(id).orElseThrow(() -> new RuntimeException("Position not found"));
        posRepo.deleteById(id);
        activityLogService.log("Position " + pos.getTitle() + " deleted", "POSITION");
    }

    @lombok.Data
    public static class PositionRequest {
        private String title;
        private String description;
        private Long departmentId;
        private String minSalary;
        private String maxSalary;
    }
}

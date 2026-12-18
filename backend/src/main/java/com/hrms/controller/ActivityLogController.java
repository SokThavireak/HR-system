package com.hrms.controller;

import com.hrms.dto.ActivityLogResponse;
import com.hrms.service.ActivityLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/activity")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
public class ActivityLogController {

    @Autowired
    private ActivityLogService activityLogService;

    @HrRead
    @GetMapping("/recent")
    public ResponseEntity<List<ActivityLogResponse>> getRecentActivity() {
        return ResponseEntity.ok(
            activityLogService.getRecentLogs().stream()
                .map(ActivityLogResponse::from)
                .collect(Collectors.toList()));
    }

    @HrRead
    @GetMapping("/all")
    public ResponseEntity<Page<ActivityLogResponse>> getAllActivity(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(
            activityLogService.getAllLogs(PageRequest.of(page, size))
                .map(ActivityLogResponse::from));
    }
}

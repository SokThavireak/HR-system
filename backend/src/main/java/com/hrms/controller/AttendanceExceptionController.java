package com.hrms.controller;

import com.hrms.service.AttendanceExceptionService;
import com.hrms.service.AttendanceExceptionService.ExceptionItem;
import com.hrms.service.AttendanceExceptionService.ExceptionsView;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AttendanceExceptionController {

    private final AttendanceExceptionService exceptionService;

    @HrRead
    @GetMapping("/admin/attendance/exceptions")
    public ResponseEntity<ExceptionsView> listAdminExceptions() {
        return ResponseEntity.ok(exceptionService.listForAdminSite());
    }

    @HrRead
    @GetMapping("/admin/attendance/exceptions/{type}/{id}")
    public ResponseEntity<ExceptionItem> getAdminExceptionDetail(
            @PathVariable String type,
            @PathVariable Long id) {
        return ResponseEntity.ok(exceptionService.getDetail(type, id, false));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/super-admin/exceptions")
    public ResponseEntity<ExceptionsView> listSuperAdminExceptions() {
        return ResponseEntity.ok(exceptionService.listForSuperAdmin());
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/super-admin/exceptions/{type}/{id}")
    public ResponseEntity<ExceptionItem> getSuperAdminExceptionDetail(
            @PathVariable String type,
            @PathVariable Long id) {
        return ResponseEntity.ok(exceptionService.getDetail(type, id, true));
    }
}

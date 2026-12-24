package com.hrms.controller;

import com.hrms.entity.Worksite;
import com.hrms.service.ExcelDataService;
import com.hrms.service.SiteAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ExcelDataController {

    private static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExcelDataService excelService;
    private final SiteAccess access;
    private final com.hrms.repository.WorksiteRepository worksiteRepo;

    // ── HR Admin & selected-site Super Admin endpoints (site-scoped) ──

    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/admin/excel/attendance/export")
    public ResponseEntity<byte[]> exportSiteAttendance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        Worksite site = access.hrSite();
        return xlsx(excelService.exportAttendance(site.getId(), from, to),
            "attendance-" + slug(site.getName()) + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/admin/excel/payroll/export")
    public ResponseEntity<byte[]> exportSitePayroll(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        Worksite site = access.hrSite();
        return xlsx(excelService.exportPayroll(site.getId(), from, to),
            "payroll-" + slug(site.getName()) + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/admin/excel/employees/export")
    public ResponseEntity<byte[]> exportSiteEmployees() throws IOException {
        Worksite site = access.hrSite();
        return xlsx(excelService.exportEmployees(site.getId()),
            "employees-" + slug(site.getName()) + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/admin/excel/employees/template")
    public ResponseEntity<byte[]> downloadEmployeeTemplate() throws IOException {
        access.hrSite();
        return xlsx(excelService.employeeImportTemplate(), "employee-import-template.xlsx");
    }

    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @PostMapping(value = "/admin/excel/employees/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExcelDataService.ImportResult> importSiteEmployees(
            @RequestParam("file") MultipartFile file) throws IOException {
        Worksite site = access.hrSite();
        return ResponseEntity.ok(excelService.importEmployees(file, site));
    }

    // ── Super Admin endpoints (selected site or all sites) ──

    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @GetMapping("/super-admin/excel/export")
    public ResponseEntity<byte[]> exportSuperAdminAll(
            @RequestParam(required = false) Long worksiteId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        access.actor();
        String scope = worksiteId != null ? "site-" + worksiteId : "all-sites";
        return xlsx(excelService.exportAllWorkbook(worksiteId, from, to),
            "hrms-super-admin-" + scope + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @GetMapping("/super-admin/excel/attendance/export")
    public ResponseEntity<byte[]> exportSuperAdminAttendance(
            @RequestParam(required = false) Long worksiteId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        access.actor();
        String scope = worksiteId != null ? "site-" + worksiteId : "all-sites";
        return xlsx(excelService.exportAttendance(worksiteId, from, to),
            "attendance-" + scope + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @GetMapping("/super-admin/excel/payroll/export")
    public ResponseEntity<byte[]> exportSuperAdminPayroll(
            @RequestParam(required = false) Long worksiteId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        access.actor();
        String scope = worksiteId != null ? "site-" + worksiteId : "all-sites";
        return xlsx(excelService.exportPayroll(worksiteId, from, to),
            "payroll-" + scope + "-" + LocalDate.now() + ".xlsx");
    }

    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @GetMapping("/super-admin/excel/employees/template")
    public ResponseEntity<byte[]> downloadSuperAdminEmployeeTemplate() throws IOException {
        access.actor();
        return xlsx(excelService.employeeImportTemplate(), "employee-import-template.xlsx");
    }

    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @PostMapping(value = "/super-admin/excel/employees/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExcelDataService.ImportResult> importSuperAdminEmployees(
            @RequestParam Long worksiteId,
            @RequestParam("file") MultipartFile file) throws IOException {
        access.actor();
        Worksite site = worksiteRepo.findById(worksiteId)
            .filter(w -> Boolean.TRUE.equals(w.getActive()))
            .orElseThrow(() -> new IllegalArgumentException("Select an active worksite before importing employees."));
        return ResponseEntity.ok(excelService.importEmployees(file, site));
    }

    private ResponseEntity<byte[]> xlsx(byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX_MEDIA_TYPE);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        headers.setCacheControl("no-store");
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    private String slug(String name) {
        if (name == null || name.isBlank()) return "site";
        return name.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}

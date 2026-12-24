package com.hrms;

import com.hrms.entity.*;
import com.hrms.repository.*;
import com.hrms.security.JwtUtil;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ExcelExportImportIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired WorksiteRepository sites;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired PayrollRepository payrollRepo;
    @Autowired JwtUtil jwt;

    private User createUser(String empId, Role.RoleName role, Worksite site, BigDecimal annualSalary) {
        return users.save(User.builder()
            .employeeId(empId)
            .email(empId + "@excel.example.test")
            .password("unused")
            .firstName("Excel")
            .lastName(empId)
            .worksite(site)
            .baseSalary(annualSalary)
            .active(true)
            .roles(new java.util.HashSet<>(Set.of(roles.findByName(role).orElseThrow())))
            .build());
    }

    private String bearer(User u, Role.RoleName role) {
        return "Bearer " + jwt.generateToken(org.springframework.security.core.userdetails.User
            .withUsername(u.getEmail())
            .password("unused")
            .authorities(role.name())
            .build());
    }

    @Test
    void hrAdminExportsSiteScopedExcelAndImportsEmployeesWithCrossSiteGuard() throws Exception {
        Worksite siteA = sites.save(Worksite.builder()
            .name("Excel North").active(true).latitude(11.55).longitude(104.91)
            .timezone("Asia/Phnom_Penh").geofenceRadiusMeters(100.0).build());
        Worksite siteB = sites.save(Worksite.builder()
            .name("Excel South").active(true).latitude(12.00).longitude(104.00)
            .timezone("Asia/Phnom_Penh").geofenceRadiusMeters(100.0).build());

        User empA = createUser("950001", Role.RoleName.ROLE_EMPLOYEE, siteA, new BigDecimal("12000.00"));
        User empB = createUser("950002", Role.RoleName.ROLE_EMPLOYEE, siteB, new BigDecimal("14400.00"));
        User hrA = createUser("950010", Role.RoleName.ROLE_HR_ADMIN, siteA, null);
        User hrViewer = createUser("950011", Role.RoleName.ROLE_HR_VIEWER, siteA, null);
        User superViewer = createUser("950012", Role.RoleName.ROLE_SUPER_ADMIN_VIEWER, siteA, null);
        User superAdmin = createUser("950013", Role.RoleName.ROLE_SUPER_ADMIN, null, null);

        LocalDate day = LocalDate.of(2026, 12, 20);
        attendanceRepo.save(Attendance.builder()
            .user(empA).date(day)
            .clockInTime(LocalDateTime.of(2026, 12, 20, 8, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 20, 17, 30))
            .checkInWorksiteId(siteA.getId()).checkInWorksiteName(siteA.getName())
            .hoursWorked(9.5).overtimeHours(1.5).lateMinutes(0)
            .status(Attendance.AttendanceStatus.PRESENT).source("WEB").build());
        attendanceRepo.save(Attendance.builder()
            .user(empB).date(day)
            .clockInTime(LocalDateTime.of(2026, 12, 20, 8, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 20, 17, 0))
            .checkInWorksiteId(siteB.getId()).checkInWorksiteName(siteB.getName())
            .hoursWorked(8.0).overtimeHours(0.0).lateMinutes(0)
            .status(Attendance.AttendanceStatus.PRESENT).source("WEB").build());

        payrollRepo.save(Payroll.builder()
            .user(empA).payPeriodStart(LocalDate.of(2026, 12, 1)).payPeriodEnd(LocalDate.of(2026, 12, 31))
            .baseSalary(new BigDecimal("1000.00")).fullTimeWorkHours(8.0).actualWorkHours(9.5)
            .overtimeHours(1.5).overtimePay(new BigDecimal("281.25")).extraSalary(BigDecimal.ZERO)
            .ilPayout(BigDecimal.ZERO).lateDeduction(BigDecimal.ZERO).outingDeduction(BigDecimal.ZERO)
            .taxDeduction(BigDecimal.ZERO).insuranceDeduction(BigDecimal.ZERO).otherDeductions(BigDecimal.ZERO)
            .grossSalary(new BigDecimal("1281.25")).totalDeductions(BigDecimal.ZERO).netSalary(new BigDecimal("1281.25"))
            .status(Payroll.PayrollStatus.DRAFT).build());
        payrollRepo.save(Payroll.builder()
            .user(empB).payPeriodStart(LocalDate.of(2026, 12, 1)).payPeriodEnd(LocalDate.of(2026, 12, 31))
            .baseSalary(new BigDecimal("1200.00")).fullTimeWorkHours(160.0).actualWorkHours(160.0)
            .overtimeHours(0.0).overtimePay(BigDecimal.ZERO).extraSalary(BigDecimal.ZERO)
            .ilPayout(BigDecimal.ZERO).lateDeduction(BigDecimal.ZERO).outingDeduction(BigDecimal.ZERO)
            .taxDeduction(BigDecimal.ZERO).insuranceDeduction(BigDecimal.ZERO).otherDeductions(BigDecimal.ZERO)
            .grossSalary(new BigDecimal("1200.00")).totalDeductions(BigDecimal.ZERO).netSalary(new BigDecimal("1200.00"))
            .status(Payroll.PayrollStatus.PAID).build());

        String hrAToken = bearer(hrA, Role.RoleName.ROLE_HR_ADMIN);
        String saToken = bearer(superAdmin, Role.RoleName.ROLE_SUPER_ADMIN);

        // Viewers, employees, and cross-role access MUST be denied (403)
        mvc.perform(get("/api/v1/admin/excel/attendance/export").header("Authorization", bearer(hrViewer, Role.RoleName.ROLE_HR_VIEWER)))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/excel/payroll/export").header("Authorization", bearer(superViewer, Role.RoleName.ROLE_SUPER_ADMIN_VIEWER)))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/excel/attendance/export").header("Authorization", bearer(empA, Role.RoleName.ROLE_EMPLOYEE)))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/super-admin/excel/export").header("Authorization", hrAToken))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/super-admin/excel/export").header("Authorization", bearer(superViewer, Role.RoleName.ROLE_SUPER_ADMIN_VIEWER)))
            .andExpect(status().isForbidden());

        // HR Admin exports Attendance Excel -> ONLY Site A row
        byte[] attBytes = mvc.perform(get("/api/v1/admin/excel/attendance/export")
                .header("Authorization", hrAToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(attBytes))) {
            Sheet sheet = wb.getSheet("Attendance");
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("950001");
            assertThat(sheet.getRow(1).getCell(7).getNumericCellValue()).isEqualTo(9.5);
        }

        // HR Admin exports Payroll Excel -> ONLY Site A row with exact net salary
        byte[] payBytes = mvc.perform(get("/api/v1/admin/excel/payroll/export")
                .header("Authorization", hrAToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(payBytes))) {
            Sheet sheet = wb.getSheet("Payroll");
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("950001");
            assertThat(sheet.getRow(1).getCell(23).getNumericCellValue()).isEqualTo(1281.25);
        }

        // Super Admin exports full multi-sheet workbook across all worksites
        byte[] saBytes = mvc.perform(get("/api/v1/super-admin/excel/export")
                .header("Authorization", saToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(saBytes))) {
            assertThat(wb.getSheet("Worksites")).isNotNull();
            assertThat(wb.getSheet("Employees")).isNotNull();
            assertThat(wb.getSheet("Attendance").getLastRowNum()).isGreaterThanOrEqualTo(2);
            assertThat(wb.getSheet("Payroll").getLastRowNum()).isGreaterThanOrEqualTo(2);
        }

        // HR Admin imports employees (.xlsx): 1 new (with 2 sessions/day), 1 update (Site A), 1 cross-site (Site B -> skipped)
        byte[] uploadBytes;
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("Employees");
            s.createRow(0).createCell(0).setCellValue("Header");
            Row r1 = s.createRow(1);
            r1.createCell(0).setCellValue("950099");
            r1.createCell(1).setCellValue("Imported");
            r1.createCell(2).setCellValue("Staff");
            r1.createCell(3).setCellValue("imported.staff@excel.example.test");
            r1.createCell(7).setCellValue("15000");
            r1.createCell(10).setCellValue("08:00");
            r1.createCell(11).setCellValue("17:00");
            r1.createCell(12).setCellValue("12:00");
            r1.createCell(13).setCellValue("13:00");

            Row r2 = s.createRow(2);
            r2.createCell(1).setCellValue("Updated");
            r2.createCell(2).setCellValue("Name");
            r2.createCell(3).setCellValue(empA.getEmail());

            Row r3 = s.createRow(3);
            r3.createCell(1).setCellValue("CrossSite");
            r3.createCell(2).setCellValue("Attempt");
            r3.createCell(3).setCellValue(empB.getEmail());

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            uploadBytes = out.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
            "file", "employees.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            uploadBytes);
        mvc.perform(multipart("/api/v1/admin/excel/employees/import")
                .file(file)
                .header("Authorization", hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(1))
            .andExpect(jsonPath("$.updated").value(1))
            .andExpect(jsonPath("$.skipped").value(1));

        User createdUser = users.findByEmail("imported.staff@excel.example.test").orElseThrow();
        assertThat(createdUser.getWorksite().getId()).isEqualTo(siteA.getId());
        assertThat(createdUser.getWorkStartTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(createdUser.getWorkEndTime()).isEqualTo(LocalTime.of(17, 0));
        assertThat(createdUser.getLunchStart()).isEqualTo(LocalTime.of(12, 0));
        assertThat(createdUser.getLunchEnd()).isEqualTo(LocalTime.of(13, 0));

        // Cross-site employee B must remain unchanged
        User untouchedB = users.findById(empB.getId()).orElseThrow();
        assertThat(untouchedB.getFirstName()).isEqualTo("Excel");

        // Super Admin imports directly into Site B via /super-admin/excel/employees/import
        byte[] saUpload;
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("Employees");
            s.createRow(0).createCell(0).setCellValue("Header");
            Row r = s.createRow(1);
            r.createCell(1).setCellValue("SuperImported");
            r.createCell(2).setCellValue("Staff");
            r.createCell(3).setCellValue("sa.imported@excel.example.test");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            saUpload = out.toByteArray();
        }
        MockMultipartFile saFile = new MockMultipartFile(
            "file", "sa-employees.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            saUpload);
        mvc.perform(multipart("/api/v1/super-admin/excel/employees/import")
                .file(saFile)
                .param("worksiteId", siteB.getId().toString())
                .header("Authorization", saToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(1));
        assertThat(users.findByEmail("sa.imported@excel.example.test").orElseThrow().getWorksite().getId())
            .isEqualTo(siteB.getId());

        // Round-trip: export employees.xlsx from Site A and import that exact exported file straight back!
        byte[] exportedEmpBytes = mvc.perform(get("/api/v1/admin/excel/employees/export")
                .header("Authorization", hrAToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        MockMultipartFile roundTripFile = new MockMultipartFile(
            "file", "employees-roundtrip.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            exportedEmpBytes);
        mvc.perform(multipart("/api/v1/admin/excel/employees/import")
                .file(roundTripFile)
                .header("Authorization", hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.updated").value(2));
    }
}

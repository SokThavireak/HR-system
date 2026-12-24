package com.hrms.service;

import com.hrms.entity.Attendance;
import com.hrms.entity.Payroll;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.PayrollRepository;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ExcelDataService {

    private static final long MAX_IMPORT_BYTES = 5L * 1024 * 1024;
    private static final String TEMP_PWD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%";
    private static final SecureRandom RNG = new SecureRandom();
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final AttendanceRepository attendanceRepo;
    private final PayrollRepository payrollRepo;
    private final UserRepository userRepo;
    private final WorksiteRepository worksiteRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final ActivityLogService activityLogService;

    public record ImportResult(int created, int updated, int skipped, List<String> errors) {}

    @Transactional(readOnly = true)
    public byte[] exportAttendance(Long siteId, LocalDate from, LocalDate to) throws IOException {
        LocalDate start = from != null ? from : LocalDate.of(2000, 1, 1);
        LocalDate end = to != null ? to : LocalDate.of(2100, 12, 31);
        List<Attendance> rows = siteId != null
            ? attendanceRepo.findForExportBySite(siteId, start, end)
            : attendanceRepo.findForExportAll(start, end);
        try (Workbook wb = new XSSFWorkbook()) {
            writeAttendanceSheet(wb, rows);
            return toBytes(wb);
        }
    }

    @Transactional(readOnly = true)
    public byte[] exportPayroll(Long siteId, LocalDate from, LocalDate to) throws IOException {
        LocalDate start = from != null ? from : LocalDate.of(2000, 1, 1);
        LocalDate end = to != null ? to : LocalDate.of(2100, 12, 31);
        List<Payroll> rows = siteId != null
            ? payrollRepo.findForExportBySite(siteId, start, end)
            : payrollRepo.findForExportAll(start, end);
        try (Workbook wb = new XSSFWorkbook()) {
            writePayrollSheet(wb, rows);
            return toBytes(wb);
        }
    }

    @Transactional(readOnly = true)
    public byte[] exportEmployees(Long siteId) throws IOException {
        List<User> rows = loadUsers(siteId);
        try (Workbook wb = new XSSFWorkbook()) {
            writeEmployeesSheet(wb, rows);
            return toBytes(wb);
        }
    }

    @Transactional(readOnly = true)
    public byte[] exportAllWorkbook(Long siteId, LocalDate from, LocalDate to) throws IOException {
        LocalDate start = from != null ? from : LocalDate.of(2000, 1, 1);
        LocalDate end = to != null ? to : LocalDate.of(2100, 12, 31);
        List<Worksite> sites = siteId != null
            ? worksiteRepo.findById(siteId).map(List::of).orElse(List.of())
            : worksiteRepo.findAll(Sort.by("id").ascending());
        List<User> employees = loadUsers(siteId);
        List<Attendance> attendances = siteId != null
            ? attendanceRepo.findForExportBySite(siteId, start, end)
            : attendanceRepo.findForExportAll(start, end);
        List<Payroll> payrolls = siteId != null
            ? payrollRepo.findForExportBySite(siteId, start, end)
            : payrollRepo.findForExportAll(start, end);
        try (Workbook wb = new XSSFWorkbook()) {
            writeWorksitesSheet(wb, sites);
            writeEmployeesSheet(wb, employees);
            writeAttendanceSheet(wb, attendances);
            writePayrollSheet(wb, payrolls);
            return toBytes(wb);
        }
    }

    public byte[] employeeImportTemplate() throws IOException {
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Employees");
            CellStyle header = headerStyle(wb);
            String[] cols = {
                "Employee ID", "First Name", "Last Name", "Email", "Phone",
                "Department", "Position", "Base Salary", "Work Hours/Day",
                "Working Days/Month", "Check-in (HH:mm)", "Check-out (HH:mm)",
                "Check-out 1 (HH:mm)", "Check-in 2 (HH:mm)", "Hire Date (YYYY-MM-DD)", "Temp Password"
            };
            writeHeader(sheet, cols, header);
            Row sample = sheet.createRow(1);
            String[] example = {
                "", "Sok", "Dara", "sok.dara@example.test", "+855-12-345-678",
                "Operations", "Staff", "12000", "8", "22",
                "08:00", "17:00", "12:00", "13:00", "2026-01-15", "TempPass123!"
            };
            for (int i = 0; i < example.length; i++) {
                sample.createCell(i).setCellValue(example[i]);
            }
            autoSize(sheet, cols.length);
            return toBytes(wb);
        }
    }

    @Transactional
    public ImportResult importEmployees(MultipartFile file, Worksite targetSite) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select an Excel (.xlsx) file to import.");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new IllegalArgumentException("Excel file must be 5 MB or smaller.");
        }
        String originalName = file.getOriginalFilename();
        if (originalName != null && !originalName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new IllegalArgumentException("Only .xlsx Excel files are supported.");
        }

        Role employeeRole = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE)
            .orElseThrow(() -> new IllegalStateException("ROLE_EMPLOYEE missing"));
        DataFormatter fmt = new DataFormatter();
        int created = 0, updated = 0, skipped = 0;
        List<String> errors = new ArrayList<>();

        try (InputStream in = file.getInputStream(); Workbook wb = new XSSFWorkbook(in)) {
            if (wb.getNumberOfSheets() == 0) {
                throw new IllegalArgumentException("Workbook contains no sheets.");
            }
            Sheet sheet = wb.getSheetAt(0);
            Map<String, Integer> colMap = buildColumnMap(sheet.getRow(0), fmt);
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (isRowEmpty(row, fmt)) continue;
                int rowNum = r + 1;
                try {
                    String empId = cellByCol(row, colMap, "employee_id", 0, fmt);
                    String firstName = cellByCol(row, colMap, "first_name", 1, fmt);
                    String lastName = cellByCol(row, colMap, "last_name", 2, fmt);
                    String email = cellByCol(row, colMap, "email", 3, fmt).toLowerCase(Locale.ROOT);
                    String phone = cellByCol(row, colMap, "phone", 4, fmt);
                    String department = cellByCol(row, colMap, "department", 5, fmt);
                    String position = cellByCol(row, colMap, "position", 6, fmt);
                    String baseSalaryStr = cellByCol(row, colMap, "base_salary", 7, fmt);
                    String workHoursStr = cellByCol(row, colMap, "work_hours", 8, fmt);
                    String workDaysStr = cellByCol(row, colMap, "work_days", 9, fmt);
                    String checkInStr = cellByCol(row, colMap, "check_in", 10, fmt);
                    String checkOutStr = cellByCol(row, colMap, "check_out", 11, fmt);
                    String lunchStartStr = cellByCol(row, colMap, "lunch_start", 12, fmt);
                    String lunchEndStr = cellByCol(row, colMap, "lunch_end", 13, fmt);
                    String hireDateStr = cellByCol(row, colMap, "hire_date", 14, fmt);
                    String tempPassword = cellByCol(row, colMap, "temp_password", 15, fmt);

                    if (firstName.isBlank() || lastName.isBlank() || email.isBlank() || !email.contains("@")) {
                        errors.add("Row " + rowNum + ": First Name, Last Name, and valid Email are required.");
                        skipped++;
                        continue;
                    }

                    BigDecimal baseSalary = parseDecimal(baseSalaryStr);
                    Double workHours = parseDouble(workHoursStr);
                    Integer workDays = parseInt(workDaysStr);
                    LocalTime checkIn = parseTime(checkInStr);
                    LocalTime checkOut = parseTime(checkOutStr);
                    LocalTime lunchStart = parseTime(lunchStartStr);
                    LocalTime lunchEnd = parseTime(lunchEndStr);
                    if ((lunchStart == null) != (lunchEnd == null)) {
                        errors.add("Row " + rowNum + ": Provide both Check-out 1 and Check-in 2 times.");
                        skipped++;
                        continue;
                    }
                    LocalDate hireDate = parseDate(hireDateStr);

                    Optional<User> existingOpt = userRepo.findByEmail(email);
                    if (existingOpt.isPresent()) {
                        User existing = existingOpt.get();
                        if (!SiteAccess.onlyRole(existing, Role.RoleName.ROLE_EMPLOYEE)
                                || existing.getWorksite() == null
                                || !Objects.equals(existing.getWorksite().getId(), targetSite.getId())) {
                            errors.add("Row " + rowNum + ": Email " + email + " belongs to another site or non-employee role.");
                            skipped++;
                            continue;
                        }
                        existing.setFirstName(firstName);
                        existing.setLastName(lastName);
                        if (!empId.isBlank()) existing.setEmployeeId(empId);
                        if (!phone.isBlank()) existing.setPhone(phone);
                        if (!department.isBlank()) existing.setDepartment(department);
                        if (!position.isBlank()) existing.setPosition(position);
                        if (baseSalary != null) existing.setBaseSalary(baseSalary);
                        if (workHours != null) existing.setWorkHoursPerDay(workHours);
                        if (workDays != null) existing.setWorkingDaysPerMonth(workDays);
                        if (checkIn != null) existing.setWorkStartTime(checkIn);
                        if (checkOut != null) existing.setWorkEndTime(checkOut);
                        if (lunchStart != null) {
                            existing.setLunchStart(lunchStart);
                            existing.setLunchEnd(lunchEnd);
                        }
                        if (hireDate != null) existing.setHireDate(hireDate);
                        if (!tempPassword.isBlank()) {
                            existing.setPassword(passwordEncoder.encode(tempPassword));
                        }
                        userRepo.save(existing);
                        updated++;
                    } else {
                        String rawPwd = tempPassword.isBlank() ? generateTempPassword() : tempPassword;
                        User user = User.builder()
                            .employeeId(empId.isBlank() ? null : empId)
                            .firstName(firstName)
                            .lastName(lastName)
                            .email(email)
                            .password(passwordEncoder.encode(rawPwd))
                            .phone(phone.isBlank() ? null : phone)
                            .department(department.isBlank() ? null : department)
                            .position(position.isBlank() ? null : position)
                            .baseSalary(baseSalary)
                            .workHoursPerDay(workHours)
                            .workingDaysPerMonth(workDays)
                            .workStartTime(checkIn)
                            .workEndTime(checkOut)
                            .lunchStart(lunchStart)
                            .lunchEnd(lunchEnd)
                            .hireDate(hireDate)
                            .worksite(targetSite)
                            .active(true)
                            .build();
                        user.getRoles().add(employeeRole);
                        userRepo.save(user);
                        created++;
                    }
                } catch (Exception ex) {
                    errors.add("Row " + rowNum + ": " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
                    skipped++;
                }
            }
        }

        activityLogService.log(
            "Excel employee import at " + targetSite.getName() + ": created=" + created + ", updated=" + updated + ", skipped=" + skipped,
            "USER");
        return new ImportResult(created, updated, skipped, errors);
    }

    private List<User> loadUsers(Long siteId) {
        if (siteId != null) {
            return userRepo.findByWorksiteId(siteId, PageRequest.of(0, 10000, Sort.by("id").ascending())).getContent();
        }
        return userRepo.findAll(Sort.by("id").ascending());
    }

    private void writeWorksitesSheet(Workbook wb, List<Worksite> sites) {
        Sheet sheet = wb.createSheet("Worksites");
        String[] cols = {"ID", "Name", "Timezone", "Latitude", "Longitude", "Radius (m)", "Active"};
        writeHeader(sheet, cols, headerStyle(wb));
        int r = 1;
        for (Worksite w : sites) {
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(w.getId() != null ? w.getId() : 0);
            setSafeStr(row, 1, w.getName());
            setSafeStr(row, 2, w.getTimezone());
            if (w.getLatitude() != null) row.createCell(3).setCellValue(w.getLatitude());
            if (w.getLongitude() != null) row.createCell(4).setCellValue(w.getLongitude());
            if (w.getGeofenceRadiusMeters() != null) row.createCell(5).setCellValue(w.getGeofenceRadiusMeters());
            row.createCell(6).setCellValue(Boolean.TRUE.equals(w.getActive()) ? "Active" : "Inactive");
        }
        autoSize(sheet, cols.length);
    }

    private void writeEmployeesSheet(Workbook wb, List<User> users) {
        Sheet sheet = wb.createSheet("Employees");
        String[] cols = {
            "Worksite", "Employee ID", "First Name", "Last Name", "Email", "Phone",
            "Roles", "Department", "Position", "Base Salary", "Work Hours/Day",
            "Working Days/Month", "Check-in", "Check-out", "Check-out 1", "Check-in 2",
            "Hire Date", "Status"
        };
        writeHeader(sheet, cols, headerStyle(wb));
        int r = 1;
        for (User u : users) {
            Row row = sheet.createRow(r++);
            setSafeStr(row, 0, u.getWorksite() != null ? u.getWorksite().getName() : "");
            setSafeStr(row, 1, u.getEmployeeId());
            setSafeStr(row, 2, u.getFirstName());
            setSafeStr(row, 3, u.getLastName());
            setSafeStr(row, 4, u.getEmail());
            setSafeStr(row, 5, u.getPhone());
            String roleNames = u.getRoles().stream().map(rl -> rl.getName().name()).sorted().reduce((a, b) -> a + ", " + b).orElse("");
            setSafeStr(row, 6, roleNames);
            setSafeStr(row, 7, u.getDepartment());
            setSafeStr(row, 8, u.getPosition());
            setNumber(row, 9, u.getBaseSalary());
            setNumber(row, 10, u.getWorkHoursPerDay());
            setNumber(row, 11, u.getWorkingDaysPerMonth());
            setSafeStr(row, 12, fmtTime(u.getWorkStartTime()));
            setSafeStr(row, 13, fmtTime(u.getWorkEndTime()));
            setSafeStr(row, 14, fmtTime(u.getLunchStart()));
            setSafeStr(row, 15, fmtTime(u.getLunchEnd()));
            setSafeStr(row, 16, u.getHireDate() != null ? u.getHireDate().toString() : "");
            row.createCell(17).setCellValue(Boolean.TRUE.equals(u.getActive()) ? "Active" : "Inactive");
        }
        autoSize(sheet, cols.length);
    }

    private void writeAttendanceSheet(Workbook wb, List<Attendance> rows) {
        Sheet sheet = wb.createSheet("Attendance");
        String[] cols = {
            "Worksite", "Employee ID", "Employee Name", "Email", "Workday",
            "Check-in", "Check-out", "Hours Worked", "Overtime Hours",
            "Late Minutes", "Status", "Source"
        };
        writeHeader(sheet, cols, headerStyle(wb));
        int r = 1;
        for (Attendance a : rows) {
            Row row = sheet.createRow(r++);
            User u = a.getUser();
            String siteName = a.getCheckInWorksiteName() != null ? a.getCheckInWorksiteName()
                : (u != null && u.getWorksite() != null ? u.getWorksite().getName() : "");
            setSafeStr(row, 0, siteName);
            setSafeStr(row, 1, u != null ? u.getEmployeeId() : "");
            setSafeStr(row, 2, u != null ? (u.getFirstName() + " " + u.getLastName()).trim() : "");
            setSafeStr(row, 3, u != null ? u.getEmail() : "");
            setSafeStr(row, 4, a.getDate() != null ? a.getDate().toString() : "");
            setSafeStr(row, 5, fmtDateTime(a.getClockInTime()));
            setSafeStr(row, 6, fmtDateTime(a.getClockOutTime()));
            setNumber(row, 7, a.getHoursWorked());
            setNumber(row, 8, a.getOvertimeHours());
            setNumber(row, 9, a.getLateMinutes());
            setSafeStr(row, 10, a.getStatus() != null ? a.getStatus().name() : "");
            setSafeStr(row, 11, a.getSource());
        }
        autoSize(sheet, cols.length);
    }

    private void writePayrollSheet(Workbook wb, List<Payroll> rows) {
        Sheet sheet = wb.createSheet("Payroll");
        String[] cols = {
            "Worksite", "Employee ID", "Employee Name", "Email", "Department", "Position",
            "Pay Period Start", "Pay Period End", "Base Salary", "Full-Time Hours", "Actual Hours",
            "Overtime Hours", "Overtime Pay", "Extra Salary", "IL Payout",
            "Late Minutes", "Late Deduction", "Outing Deduction",
            "Tax Deduction", "Insurance Deduction", "Other Deductions",
            "Gross Salary", "Total Deductions", "Net Salary", "Status", "Payment Date"
        };
        writeHeader(sheet, cols, headerStyle(wb));
        int r = 1;
        for (Payroll p : rows) {
            Row row = sheet.createRow(r++);
            User u = p.getUser();
            setSafeStr(row, 0, u != null && u.getWorksite() != null ? u.getWorksite().getName() : "");
            setSafeStr(row, 1, u != null ? u.getEmployeeId() : "");
            setSafeStr(row, 2, u != null ? (u.getFirstName() + " " + u.getLastName()).trim() : "");
            setSafeStr(row, 3, u != null ? u.getEmail() : "");
            setSafeStr(row, 4, u != null ? u.getDepartment() : "");
            setSafeStr(row, 5, u != null ? u.getPosition() : "");
            setSafeStr(row, 6, p.getPayPeriodStart() != null ? p.getPayPeriodStart().toString() : "");
            setSafeStr(row, 7, p.getPayPeriodEnd() != null ? p.getPayPeriodEnd().toString() : "");
            setNumber(row, 8, p.getBaseSalary());
            setNumber(row, 9, p.getFullTimeWorkHours());
            setNumber(row, 10, p.getActualWorkHours());
            setNumber(row, 11, p.getOvertimeHours());
            setNumber(row, 12, p.getOvertimePay());
            setNumber(row, 13, p.getExtraSalary());
            setNumber(row, 14, p.getIlPayout());
            setNumber(row, 15, p.getLateMinutes());
            setNumber(row, 16, p.getLateDeduction());
            setNumber(row, 17, p.getOutingDeduction());
            setNumber(row, 18, p.getTaxDeduction());
            setNumber(row, 19, p.getInsuranceDeduction());
            setNumber(row, 20, p.getOtherDeductions());
            setNumber(row, 21, p.getGrossSalary());
            setNumber(row, 22, p.getTotalDeductions());
            setNumber(row, 23, p.getNetSalary());
            setSafeStr(row, 24, p.getStatus() != null ? p.getStatus().name() : "");
            setSafeStr(row, 25, p.getPaymentDate() != null ? p.getPaymentDate().toString() : "");
        }
        autoSize(sheet, cols.length);
    }

    private CellStyle headerStyle(Workbook wb) {
        Font font = wb.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        CellStyle style = wb.createCellStyle();
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_RED.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private void writeHeader(Sheet sheet, String[] cols, CellStyle style) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < cols.length; i++) {
            Cell c = header.createCell(i);
            c.setCellValue(cols[i]);
            c.setCellStyle(style);
        }
        sheet.createFreezePane(0, 1);
    }

    private void autoSize(Sheet sheet, int cols) {
        for (int i = 0; i < cols; i++) {
            sheet.autoSizeColumn(i);
        }
    }

    private byte[] toBytes(Workbook wb) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.write(out);
            return out.toByteArray();
        }
    }

    private void setSafeStr(Row row, int col, String value) {
        if (value == null) {
            row.createCell(col).setCellValue("");
            return;
        }
        String safe = value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        row.createCell(col).setCellValue(safe);
    }

    private void setNumber(Row row, int col, BigDecimal val) {
        if (val != null) row.createCell(col).setCellValue(val.doubleValue());
    }

    private void setNumber(Row row, int col, Double val) {
        if (val != null) row.createCell(col).setCellValue(val);
    }

    private void setNumber(Row row, int col, Integer val) {
        if (val != null) row.createCell(col).setCellValue(val);
    }

    private String fmtDateTime(LocalDateTime dt) {
        return dt == null ? "" : dt.format(DT_FMT);
    }

    private String fmtTime(LocalTime t) {
        return t == null ? "" : t.format(TIME_FMT);
    }

    private boolean isRowEmpty(Row row, DataFormatter fmt) {
        if (row == null) return true;
        for (int i = 0; i < 16; i++) {
            Cell c = row.getCell(i);
            if (c != null && !fmt.formatCellValue(c).trim().isEmpty()) return false;
        }
        return true;
    }

    private Map<String, Integer> buildColumnMap(Row headerRow, DataFormatter fmt) {
        Map<String, Integer> map = new HashMap<>();
        if (headerRow == null) return map;
        for (int i = 0; i < headerRow.getLastCellNum(); i++) {
            String raw = cellStr(headerRow, i, fmt).toLowerCase(Locale.ROOT);
            if (raw.isEmpty()) continue;
            if (raw.startsWith("employee id")) map.put("employee_id", i);
            else if (raw.startsWith("first name")) map.put("first_name", i);
            else if (raw.startsWith("last name")) map.put("last_name", i);
            else if (raw.equals("email")) map.put("email", i);
            else if (raw.equals("phone")) map.put("phone", i);
            else if (raw.equals("department")) map.put("department", i);
            else if (raw.equals("position")) map.put("position", i);
            else if (raw.startsWith("base salary")) map.put("base_salary", i);
            else if (raw.startsWith("work hours")) map.put("work_hours", i);
            else if (raw.startsWith("working days")) map.put("work_days", i);
            else if (raw.equals("check-in") || raw.startsWith("check-in (")) map.put("check_in", i);
            else if (raw.equals("check-out") || raw.startsWith("check-out (")) map.put("check_out", i);
            else if (raw.startsWith("check-out 1")) map.put("lunch_start", i);
            else if (raw.startsWith("check-in 2")) map.put("lunch_end", i);
            else if (raw.startsWith("hire date")) map.put("hire_date", i);
            else if (raw.contains("password")) map.put("temp_password", i);
        }
        return map.containsKey("email") ? map : Map.of();
    }

    private String cellByCol(Row row, Map<String, Integer> colMap, String key, int fallbackIdx, DataFormatter fmt) {
        if (!colMap.isEmpty()) {
            Integer idx = colMap.get(key);
            return idx == null ? "" : cellStr(row, idx, fmt);
        }
        return cellStr(row, fallbackIdx, fmt);
    }

    private String cellStr(Row row, int idx, DataFormatter fmt) {
        Cell c = row.getCell(idx);
        if (c == null) return "";
        String v = fmt.formatCellValue(c).trim();
        if (v.startsWith("'")) v = v.substring(1);
        return v;
    }

    private BigDecimal parseDecimal(String s) {
        if (s.isBlank()) return null;
        return new BigDecimal(s.replace(",", "").replace("$", "").trim());
    }

    private Double parseDouble(String s) {
        if (s.isBlank()) return null;
        return Double.parseDouble(s.trim());
    }

    private Integer parseInt(String s) {
        if (s.isBlank()) return null;
        return (int) Math.round(Double.parseDouble(s.trim()));
    }

    private LocalTime parseTime(String s) {
        if (s.isBlank()) return null;
        String clean = s.trim();
        if (clean.length() == 4 && clean.charAt(1) == ':') clean = "0" + clean;
        return LocalTime.parse(clean.length() > 5 ? clean.substring(0, 5) : clean);
    }

    private LocalDate parseDate(String s) {
        if (s.isBlank()) return null;
        return LocalDate.parse(s.trim());
    }

    private String generateTempPassword() {
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            sb.append(TEMP_PWD_CHARS.charAt(RNG.nextInt(TEMP_PWD_CHARS.length())));
        }
        return sb.toString();
    }
}

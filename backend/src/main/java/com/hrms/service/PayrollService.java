package com.hrms.service;

import com.hrms.entity.Payroll;
import com.hrms.entity.Payroll.PayrollStatus;
import com.hrms.entity.User;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.PayrollRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PayrollService {

    private final SiteAccess access;
    private final PayrollRepository payrollRepo;
    private final UserRepository userRepo;
    private final AttendanceRepository attendanceRepo;
    private final com.hrms.repository.LeaveRequestRepository leaveRepo;

    @Transactional
    public Payroll calculateAndCreate(String employeeId, Double fullTimeWorkHours, BigDecimal tax,
                                      BigDecimal insurance, BigDecimal otherDeductions,
                                      java.time.LocalDate periodStart, java.time.LocalDate periodEnd) {
        User user = userRepo.findByEmployeeId(employeeId).orElseGet(() -> {
            try {
                return userRepo.findById(Long.parseLong(employeeId)).orElseThrow(() -> new RuntimeException("User not found"));
            } catch (NumberFormatException e) {
                throw new RuntimeException("User not found");
            }
        });
        SiteAccess.requireEmployee(user, access.hrSite().getId());
        Long userId = user.getId();
        if (user.getBaseSalary() == null)
            throw new RuntimeException("Employee has no base salary set");
        if (fullTimeWorkHours == null || fullTimeWorkHours <= 0)
            throw new RuntimeException("Full-time work hours must be greater than 0");

        var existing = payrollRepo.findByUserIdAndPayPeriodStartAndPayPeriodEnd(userId, periodStart, periodEnd);
        if (existing.isPresent()) return existing.get();

        // Monthly salary = annual / 12
        BigDecimal monthlySalary = user.getBaseSalary()
                .divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);

        double actualWorkHours = calculateActualWorkHours(userId, periodStart, periodEnd);
        double overtimeHours = Math.max(0, actualWorkHours - fullTimeWorkHours);

        BigDecimal hourlyRate = monthlySalary
                .divide(BigDecimal.valueOf(fullTimeWorkHours), 2, RoundingMode.HALF_UP);

        BigDecimal overtimePay = hourlyRate
                .multiply(BigDecimal.valueOf(overtimeHours))
                .multiply(new BigDecimal("1.5"))
                .setScale(2, RoundingMode.HALF_UP);

        double extraHours = Math.max(0, actualWorkHours - fullTimeWorkHours);
        BigDecimal extraSalary = hourlyRate
                .multiply(BigDecimal.valueOf(extraHours))
                .setScale(2, RoundingMode.HALF_UP);

        int totalLateMinutes = calculateTotalLateMinutes(userId, periodStart, periodEnd);
        BigDecimal lateDeduction = calculateLateDeduction(userId, totalLateMinutes, monthlySalary,
                periodStart, periodEnd);

        // ── IL Payout: unused IL days paid at OT rate (once per year) ──
        BigDecimal ilPayout = BigDecimal.ZERO;
        if (Boolean.FALSE.equals(user.getUnusedIlPaid())) {
            java.time.LocalDate startOfYear = periodEnd.withDayOfYear(1);
            java.time.LocalDate endOfYear = periodEnd.withDayOfYear(periodEnd.lengthOfYear());
            long ilUsed = leaveRepo.countByUserAndTypeAndDateRange(userId, com.hrms.entity.LeaveRequest.LeaveType.IL, startOfYear, endOfYear);
            int unusedIlDays = user.getIlLeaveEntitlement() - (int) ilUsed;
            if (unusedIlDays > 0) {
                ilPayout = hourlyRate
                    .multiply(BigDecimal.valueOf(unusedIlDays))
                    .multiply(BigDecimal.valueOf(8))
                    .multiply(new BigDecimal("1.5"))
                    .setScale(2, RoundingMode.HALF_UP);
                user.setUnusedIlPaid(true);
                userRepo.save(user);
            }
        }

        BigDecimal taxAmt = tax != null ? tax : BigDecimal.ZERO;
        BigDecimal insAmt = insurance != null ? insurance : BigDecimal.ZERO;
        BigDecimal otherDed = otherDeductions != null ? otherDeductions : BigDecimal.ZERO;

        BigDecimal gross = monthlySalary.add(extraSalary).add(overtimePay).add(ilPayout);
        BigDecimal totalDed = taxAmt.add(insAmt).add(otherDed).add(lateDeduction);
        BigDecimal net = gross.subtract(totalDed);

        Payroll p = Payroll.builder()
            .user(user)
            .payPeriodStart(periodStart)
            .payPeriodEnd(periodEnd)
            .baseSalary(monthlySalary)
            .fullTimeWorkHours(fullTimeWorkHours)
            .actualWorkHours(actualWorkHours)
            .overtimeHours(overtimeHours)
            .overtimePay(overtimePay)
            .extraSalary(extraSalary)
            .ilPayout(ilPayout)
            .lateDeduction(lateDeduction)
            .lateMinutes(totalLateMinutes)
            .taxDeduction(taxAmt)
            .insuranceDeduction(insAmt)
            .otherDeductions(otherDed)
            .grossSalary(gross)
            .totalDeductions(totalDed)
            .netSalary(net)
            .status(PayrollStatus.DRAFT)
            .build();
        return payrollRepo.save(p);
    }

    private double calculateActualWorkHours(Long userId, java.time.LocalDate start, java.time.LocalDate end) {
        Double sum = attendanceRepo.sumHoursWorked(userId, start, end);
        return sum != null ? sum : 0.0;
    }

    private int calculateTotalLateMinutes(Long userId, java.time.LocalDate start, java.time.LocalDate end) {
        Integer sum = attendanceRepo.sumLateMinutesExcludingLeave(userId, start, end);
        return sum != null ? sum : 0;
    }

    private BigDecimal calculateLateDeduction(Long userId, int totalLateMinutes, BigDecimal baseSalary,
                                               java.time.LocalDate periodStart, java.time.LocalDate periodEnd) {
        if (totalLateMinutes <= 0) return BigDecimal.ZERO;

        long lateDays = attendanceRepo.countLateDaysExcludingLeave(userId, periodStart, periodEnd);
        if (lateDays == 0) return BigDecimal.ZERO;

        int avgLatePerDay = totalLateMinutes / (int) lateDays;
        BigDecimal dailySalary = baseSalary.divide(BigDecimal.valueOf(26), 2, RoundingMode.HALF_UP);

        BigDecimal deductionPerDay;
        if (avgLatePerDay > 60) {
            deductionPerDay = dailySalary.multiply(new BigDecimal("0.5"));
        } else if (avgLatePerDay > 30) {
            deductionPerDay = new BigDecimal("15");
        } else {
            deductionPerDay = new BigDecimal("5");
        }

        return deductionPerDay.multiply(BigDecimal.valueOf(lateDays)).setScale(2, RoundingMode.HALF_UP);
    }

    public Page<Payroll> getAll(Pageable page) {
        return payrollRepo.atSite(access.hrSite().getId(), page);
    }

    public List<Payroll> getByUser(Long userId) {
        access.employee(userId);
        return payrollRepo.findByUserIdOrderByPayPeriodEndDesc(userId);
    }

    @Transactional
    public Payroll processPayroll(Long id) {
        Payroll p = getById(id);
        p.setStatus(PayrollStatus.PROCESSED);
        return payrollRepo.save(p);
    }

    @Transactional
    public Payroll markPaid(Long id) {
        Payroll p = getById(id);
        p.setStatus(PayrollStatus.PAID);
        p.setPaymentDate(java.time.LocalDate.now());
        return payrollRepo.save(p);
    }

    public Payroll getById(Long id) {
        Payroll p = payrollRepo.findByIdWithUser(id).orElseThrow(() -> new RuntimeException("Payroll not found"));
        SiteAccess.requireEmployee(p.getUser(), access.hrSite().getId());
        return p;
    }

    @Transactional
    public void delete(Long id) {
        payrollRepo.delete(getById(id));
    }

    @Transactional
    public void bulkProcess() {
        payrollRepo.atSiteByStatus(access.hrSite().getId(), PayrollStatus.DRAFT).forEach(p -> {
            p.setStatus(PayrollStatus.PROCESSED);
            payrollRepo.save(p);
        });
    }

    @Transactional
    public void bulkPay() {
        payrollRepo.atSiteByStatus(access.hrSite().getId(), PayrollStatus.PROCESSED).forEach(p -> {
            p.setStatus(PayrollStatus.PAID);
            p.setPaymentDate(java.time.LocalDate.now());
            payrollRepo.save(p);
        });
    }

    @Transactional
    public Payroll updatePayroll(Long id, BigDecimal taxDeduction, BigDecimal insuranceDeduction,
                                 BigDecimal otherDeductions, String notes) {
        Payroll p = getById(id);
        if (taxDeduction != null) p.setTaxDeduction(taxDeduction);
        if (insuranceDeduction != null) p.setInsuranceDeduction(insuranceDeduction);
        if (otherDeductions != null) p.setOtherDeductions(otherDeductions);
        if (notes != null) p.setNotes(notes);

        BigDecimal totalDed = p.getTaxDeduction().add(p.getInsuranceDeduction()).add(p.getOtherDeductions()).add(p.getLateDeduction() != null ? p.getLateDeduction() : BigDecimal.ZERO);
        BigDecimal gross = p.getBaseSalary().add(p.getExtraSalary() != null ? p.getExtraSalary() : BigDecimal.ZERO).add(p.getOvertimePay() != null ? p.getOvertimePay() : BigDecimal.ZERO).add(p.getIlPayout() != null ? p.getIlPayout() : BigDecimal.ZERO);
        p.setGrossSalary(gross);
        p.setTotalDeductions(totalDed);
        p.setNetSalary(gross.subtract(totalDed));

        return payrollRepo.save(p);
    }

    public BigDecimal sumPaidNet() {
        return payrollRepo.sumPaidNet(access.hrSite().getId());
    }
}

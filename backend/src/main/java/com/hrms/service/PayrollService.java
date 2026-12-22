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
    private final com.hrms.repository.OvertimeRequestRepository overtime;
    private final com.hrms.repository.OutingRepository outings;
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
        userRepo.findByIdForUpdate(userId).orElseThrow();
        if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart))
            throw new IllegalArgumentException("Invalid payroll period");
        if (user.getBaseSalary() == null)
            throw new RuntimeException("Employee has no base salary set");
        if (fullTimeWorkHours == null || fullTimeWorkHours <= 0)
            throw new RuntimeException("Full-time work hours must be greater than 0");

        var existing = payrollRepo.findByUserIdAndPayPeriodStartAndPayPeriodEnd(userId, periodStart, periodEnd);
        if (existing.isPresent()) return existing.get();

        // Monthly salary = annual / 12
        BigDecimal monthlySalary = user.getBaseSalary()
                .divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);

        if (payrollRepo.existsByUserIdAndPayPeriodStartLessThanEqualAndPayPeriodEndGreaterThanEqual(
                userId, periodEnd, periodStart))
            throw new IllegalStateException("A payroll already covers part of this period");
        Long site = user.getWorksite().getId();
        var requests = overtime.findByEmployeeIdAndWorksiteIdAndWorkdayBetween(userId, site, periodStart, periodEnd);
        var trips = outings.findByUserIdAndSiteIdAndWorkdayBetween(userId, site, periodStart, periodEnd);
        if (requests.stream().anyMatch(r -> r.getStatus() == com.hrms.entity.OvertimeRequest.Status.PENDING)
                || trips.stream().anyMatch(t -> "PENDING".equals(t.getStatus())))
            throw new IllegalStateException("Review pending overtime and outings before generating payroll");

        BigDecimal hourlyRate = monthlySalary.divide(BigDecimal.valueOf(fullTimeWorkHours), 2, RoundingMode.HALF_UP);
        long otMinutes = 0;
        BigDecimal weightedMinutes = BigDecimal.ZERO;
        long unpaidMinutes = 0;
        long unpaidOvertime = 0;
        var rows = attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(userId, periodStart, periodEnd);
        for (var row : rows) {
            if (row.getCheckInWorksiteId() != null && !site.equals(row.getCheckInWorksiteId()))
                throw new IllegalStateException("Review payroll for transferred employees separately");
            if (row.awaitingReturn() || (row.getClockInTime() != null && row.getClockOutTime() == null))
                throw new IllegalStateException("Resolve incomplete shifts before generating payroll");
            long unpaidOt = 0;
            for (var trip : trips) {
                if (!"UNPAID".equals(trip.getStatus()) || !trip.getWorkday().equals(row.getDate())) continue;
                unpaidMinutes += unpaidOverlap(row, trip, false);
                unpaidOt += unpaidOverlap(row, trip, true);
            }
            unpaidOvertime += unpaidOt;
            for (var req : requests) {
                if (req.getStatus() != com.hrms.entity.OvertimeRequest.Status.APPROVED
                        || !req.getWorkday().equals(row.getDate())) continue;
                if (req.getAttendanceId() == null)
                    ManualOvertime.requireWorked(row, site, req.getMinutes(), req.getPeriodsJson());
                long minutes = Math.max(0, req.getMinutes() - unpaidOt);
                otMinutes += minutes;
                BigDecimal rate = req.getMultiplier() == null ? new BigDecimal("1.50") : req.getMultiplier();
                weightedMinutes = weightedMinutes.add(rate.multiply(BigDecimal.valueOf(minutes)));
            }
        }
        if (requests.stream().anyMatch(r -> r.getStatus() == com.hrms.entity.OvertimeRequest.Status.APPROVED
                && rows.stream().noneMatch(a -> a.getDate().equals(r.getWorkday()) && a.getClockOutTime() != null)))
            throw new IllegalStateException("An approved overtime request needs completed attendance for payroll");
        double actualWorkHours = Math.max(0, calculateActualWorkHours(userId, periodStart, periodEnd)
            - (unpaidMinutes + unpaidOvertime) / 60.0);
        double overtimeHours = otMinutes / 60.0;
        BigDecimal overtimePay = hourlyRate.multiply(weightedMinutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
        BigDecimal outingDeduction = hourlyRate.multiply(BigDecimal.valueOf(unpaidMinutes))
            .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
        BigDecimal extraSalary = BigDecimal.ZERO;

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
        BigDecimal totalDed = taxAmt.add(insAmt).add(otherDed).add(lateDeduction).add(outingDeduction);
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
            .outingDeduction(outingDeduction)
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

    // Intersect an unpaid outing with recorded work. Never deduct lunch or charge OT twice.
    private long unpaidOverlap(com.hrms.entity.Attendance row, com.hrms.entity.Outing trip, boolean overtimePart) {
        if (row.getClockInTime() == null || row.getClockOutTime() == null) return 0;
        var zone = row.getWorksiteTimezone() == null ? row.getUser().getWorksite().resolvedZoneId()
            : java.time.ZoneId.of(row.getWorksiteTimezone());
        var from = trip.getWorkday().atTime(trip.getDeparture()).atZone(zone).toInstant();
        var to = trip.getWorkday().atTime(trip.getArrival()).atZone(zone).toInstant();
        var start = row.getClockInTime().atZone(zone).toInstant();
        var end = row.getClockOutTime().atZone(zone).toInstant();
        var split = Boolean.TRUE.equals(row.getDayOff()) ? start :
            row.getScheduledEndAt() == null ? end : row.getScheduledEndAt();
        if (overtimePart && split.isAfter(start)) start = split;
        if (!overtimePart && split.isBefore(end)) end = split;
        if (start.isAfter(from)) from = start;
        if (end.isBefore(to)) to = end;
        long minutes = java.time.Duration.between(from, to).toMinutes();
        if (row.getLunchOut() != null && row.getReturnAt() != null) {
            var left = row.getLunchOut().isAfter(from) ? row.getLunchOut() : from;
            var right = row.getReturnAt().isBefore(to) ? row.getReturnAt() : to;
            minutes -= Math.max(0, java.time.Duration.between(left, right).toMinutes());
        }
        return Math.max(0, minutes);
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

        BigDecimal totalDed = p.getTaxDeduction().add(p.getInsuranceDeduction()).add(p.getOtherDeductions()).add(p.getOutingDeduction() == null ? BigDecimal.ZERO : p.getOutingDeduction())
            .add(p.getLateDeduction() != null ? p.getLateDeduction() : BigDecimal.ZERO);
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

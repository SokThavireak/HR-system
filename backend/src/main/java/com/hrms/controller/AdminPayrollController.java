package com.hrms.controller;

import com.hrms.dto.PayrollResponse;
import com.hrms.entity.Payroll;
import com.hrms.service.ActivityLogService;
import com.hrms.service.PayrollService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin/payroll")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminPayrollController {

    private final PayrollService payrollService;
    private final ActivityLogService activityLogService;

    @PostMapping("/calculate")
    public PayrollResponse calculate(@RequestBody PayrollCalcRequest req) {
        Payroll p = payrollService.calculateAndCreate(
            req.getEmployeeId(), req.getFullTimeWorkHours(), req.getTaxDeduction(),
            req.getInsuranceDeduction(), req.getOtherDeductions(),
            req.getPayPeriodStart(), req.getPayPeriodEnd()
        );
        activityLogService.log("Payroll calculated for employee " + req.getEmployeeId(), "PAYROLL");
        return PayrollResponse.from(p);
    }

    @HrRead
    @GetMapping
    public Page<PayrollResponse> getPayrolls(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "200") int size) {
        return payrollService.getAll(PageRequest.of(page, size)).map(PayrollResponse::from);
    }

    @HrRead
    @GetMapping("/user/{userId}")
    public List<PayrollResponse> getByUser(@PathVariable Long userId) {
        return payrollService.getByUser(userId).stream()
            .map(PayrollResponse::from)
            .collect(Collectors.toList());
    }

    @PutMapping("/{id}/process")
    public PayrollResponse process(@PathVariable Long id) {
        Payroll p = payrollService.processPayroll(id);
        activityLogService.log("Payroll processed for " + p.getUser().getFirstName() + " " + p.getUser().getLastName(), "PAYROLL");
        return PayrollResponse.from(p);
    }

    @PutMapping("/{id}/pay")
    public PayrollResponse pay(@PathVariable Long id) {
        Payroll p = payrollService.markPaid(id);
        activityLogService.log("Payroll paid for " + p.getUser().getFirstName() + " " + p.getUser().getLastName(), "PAYROLL");
        return PayrollResponse.from(p);
    }

    @HrRead
    @GetMapping("/{id}")
    public PayrollResponse getById(@PathVariable Long id) {
        return PayrollResponse.from(payrollService.getById(id));
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        payrollService.delete(id);
    }

    @PutMapping("/{id}")
    public PayrollResponse update(@PathVariable Long id, @RequestBody PayrollUpdateRequest req) {
        return PayrollResponse.from(
            payrollService.updatePayroll(id, req.getTaxDeduction(), req.getInsuranceDeduction(), req.getOtherDeductions(), req.getNotes()));
    }

    @PostMapping("/bulk-process")
    public void bulkProcess() {
        payrollService.bulkProcess();
        activityLogService.log("Bulk payroll processing completed", "PAYROLL");
    }

    @PostMapping("/bulk-pay")
    public void bulkPay() {
        payrollService.bulkPay();
        activityLogService.log("Bulk payroll payment completed", "PAYROLL");
    }

    @HrRead
    @GetMapping("/sum-paid")
    public BigDecimal sumPaidNet() {
        return payrollService.sumPaidNet();
    }

    @lombok.Data
    public static class PayrollCalcRequest {
        private String employeeId;
        private Double fullTimeWorkHours;
        private BigDecimal taxDeduction;
        private BigDecimal insuranceDeduction;
        private BigDecimal otherDeductions;
        private LocalDate payPeriodStart;
        private LocalDate payPeriodEnd;
    }

    @lombok.Data
    public static class PayrollUpdateRequest {
        private Long id;
        private BigDecimal taxDeduction;
        private BigDecimal insuranceDeduction;
        private BigDecimal otherDeductions;
        private String notes;
    }
}

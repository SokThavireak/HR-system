package com.hrms.dto;

import com.hrms.entity.Payroll;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PayrollResponse {
    private Long id;
    private UserSummaryResponse user;
    private LocalDate payPeriodStart;
    private LocalDate payPeriodEnd;
    private BigDecimal baseSalary;
    private Double fullTimeWorkHours;
    private Double actualWorkHours;
    private Double overtimeHours;
    private BigDecimal overtimePay;
    private BigDecimal extraSalary;
    private BigDecimal ilPayout;
    private BigDecimal lateDeduction;
    private BigDecimal outingDeduction;
    private Integer lateMinutes;
    private BigDecimal taxDeduction;
    private BigDecimal insuranceDeduction;
    private BigDecimal otherDeductions;
    private BigDecimal grossSalary;
    private BigDecimal totalDeductions;
    private BigDecimal netSalary;
    private Payroll.PayrollStatus status;
    private LocalDate paymentDate;
    private String notes;

    public static PayrollResponse from(Payroll p) {
        if (p == null) {
            return null;
        }
        return PayrollResponse.builder()
            .id(p.getId())
            .user(UserSummaryResponse.from(p.getUser()))
            .payPeriodStart(p.getPayPeriodStart())
            .payPeriodEnd(p.getPayPeriodEnd())
            .baseSalary(p.getBaseSalary())
            .fullTimeWorkHours(p.getFullTimeWorkHours())
            .actualWorkHours(p.getActualWorkHours())
            .overtimeHours(p.getOvertimeHours())
            .overtimePay(p.getOvertimePay())
            .extraSalary(p.getExtraSalary())
            .ilPayout(p.getIlPayout())
            .lateDeduction(p.getLateDeduction())
            .outingDeduction(p.getOutingDeduction())
            .lateMinutes(p.getLateMinutes())
            .taxDeduction(p.getTaxDeduction())
            .insuranceDeduction(p.getInsuranceDeduction())
            .otherDeductions(p.getOtherDeductions())
            .grossSalary(p.getGrossSalary())
            .totalDeductions(p.getTotalDeductions())
            .netSalary(p.getNetSalary())
            .status(p.getStatus())
            .paymentDate(p.getPaymentDate())
            .notes(p.getNotes())
            .build();
    }
}

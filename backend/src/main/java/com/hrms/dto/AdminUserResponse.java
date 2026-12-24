package com.hrms.dto;

import com.hrms.entity.User;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Explicit response DTO for HR admin employee management screens (/admin/users/**).
 * Never exposes password hashes.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminUserResponse {
    private Long id;
    private String employeeId;
    private String email;
    private String firstName;
    private String lastName;
    private String phone;
    private String department;
    private String position;
    private BigDecimal baseSalary;
    private Double workHoursPerDay;
    private Integer workingDaysPerMonth;
    private LocalTime workStartTime;
    private Long shiftTemplateId;
    private java.time.LocalTime workEndTime;
    private java.time.LocalTime lunchStart;
    private java.time.LocalTime lunchEnd;
    private LocalDate hireDate;
    private Boolean active;
    private Integer ilLeaveEntitlement;
    private Integer ilLeaveUsed;
    private Integer sickLeaveEntitlement;
    private Integer sickLeaveUsed;
    private Integer specialLeaveEntitlement;
    private Integer specialLeaveUsed;
    private Boolean unusedIlPaid;
    private Set<String> roles;
    private WorksiteSummaryResponse worksite;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static AdminUserResponse from(User user) {
        if (user == null) {
            return null;
        }
        return AdminUserResponse.builder()
            .id(user.getId())
            .employeeId(user.getEmployeeId())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .phone(user.getPhone())
            .department(user.getDepartment())
            .position(user.getPosition())
            .baseSalary(user.getBaseSalary())
            .workHoursPerDay(user.getWorkHoursPerDay())
            .workingDaysPerMonth(user.getWorkingDaysPerMonth())
            .workStartTime(user.getWorkStartTime())
            .workEndTime(user.getWorkEndTime()).shiftTemplateId(user.getShiftTemplateId())
            .lunchStart(user.getLunchStart())
            .lunchEnd(user.getLunchEnd())
            .hireDate(user.getHireDate())
            .active(user.getActive())
            .ilLeaveEntitlement(user.getIlLeaveEntitlement())
            .ilLeaveUsed(user.getIlLeaveUsed())
            .sickLeaveEntitlement(user.getSickLeaveEntitlement())
            .sickLeaveUsed(user.getSickLeaveUsed())
            .specialLeaveEntitlement(user.getSpecialLeaveEntitlement())
            .specialLeaveUsed(user.getSpecialLeaveUsed())
            .unusedIlPaid(user.getUnusedIlPaid())
            .roles(user.getRoles().stream()
                .map(r -> r.getName().name())
                .collect(Collectors.toSet()))
            .worksite(WorksiteSummaryResponse.from(user.getWorksite()))
            .createdAt(user.getCreatedAt())
            .updatedAt(user.getUpdatedAt())
            .build();
    }
}

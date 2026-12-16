package com.hrms.dto;

import com.hrms.entity.User;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Explicit response DTO for an authenticated user's own profile (/auth/me, /employee/profile).
 * Never exposes password hashes.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserProfileResponse {
    private Long id;
    private String employeeId;
    private String email;
    private String firstName;
    private String lastName;
    private String phone;
    private String department;
    private String position;
    private BigDecimal baseSalary;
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
    private Boolean worksiteAssigned;
    private String worksiteNotice;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static UserProfileResponse from(User user) {
        if (user == null) {
            return null;
        }
        boolean hasSite = user.getWorksite() != null;
        return UserProfileResponse.builder()
            .id(user.getId())
            .employeeId(user.getEmployeeId())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .phone(user.getPhone())
            .department(user.getDepartment())
            .position(user.getPosition())
            .baseSalary(user.getBaseSalary())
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
            .worksiteAssigned(hasSite)
            .worksiteNotice(hasSite ? null : "You are not assigned to a worksite yet. Please contact your Super Admin to assign your worksite before checking in or out.")
            .createdAt(user.getCreatedAt())
            .updatedAt(user.getUpdatedAt())
            .build();
    }
}

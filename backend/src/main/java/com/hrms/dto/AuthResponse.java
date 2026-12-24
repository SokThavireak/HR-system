package com.hrms.dto;

import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AuthResponse {
    private String token;
    private Long id;
    private String employeeId;
    private String email;
    private String firstName;
    private String lastName;
    private String phone;
    private Set<String> roles;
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
    private WorksiteSummaryResponse worksite;
    private Boolean worksiteAssigned;
    private String worksiteNotice;

    public static AuthResponse fromUser(com.hrms.entity.User user, String token) {
        boolean hasSite = user.getWorksite() != null;
        return AuthResponse.builder()
            .token(token)
            .id(user.getId())
            .employeeId(user.getEmployeeId())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .phone(user.getPhone())
            .roles(user.getRoles().stream().map(r -> r.getName().name()).collect(Collectors.toSet()))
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
            .worksite(WorksiteSummaryResponse.from(user.getWorksite()))
            .worksiteAssigned(hasSite)
            .worksiteNotice(hasSite ? null : "You are not assigned to a worksite yet. Please contact your Super Admin to assign your worksite before checking in or out.")
            .build();
    }
}

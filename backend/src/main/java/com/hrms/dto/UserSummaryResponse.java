package com.hrms.dto;

import com.hrms.entity.User;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserSummaryResponse {
    private Long id;
    private String employeeId;
    private String email;
    private String firstName;
    private String lastName;
    private String department;
    private String position;

    public static UserSummaryResponse from(User user) {
        if (user == null) {
            return null;
        }
        return UserSummaryResponse.builder()
            .id(user.getId())
            .employeeId(user.getEmployeeId())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .department(user.getDepartment())
            .position(user.getPosition())
            .build();
    }
}

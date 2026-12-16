package com.hrms.dto;

import com.hrms.entity.ActivityLog;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ActivityLogResponse {
    private Long id;
    private String message;
    private String type;
    private LocalDateTime timestamp;

    public static ActivityLogResponse from(ActivityLog log) {
        if (log == null) {
            return null;
        }
        return ActivityLogResponse.builder()
            .id(log.getId())
            .message(log.getMessage())
            .type(log.getType())
            .timestamp(log.getTimestamp())
            .build();
    }
}

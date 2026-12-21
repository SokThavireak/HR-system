package com.hrms.dto;

import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Read-only attendance receipt returned by Web (/employee/attendance/status)
 * and Telegram (/telegram/mini-app/status, /telegram/mini-app/session).
 * Always reflects the worksite snapshot recorded on the punch so later
 * reassignment does not rewrite historical receipts.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AttendanceReceiptResponse {
    private String state;              // NO_HISTORY | CHECKED_IN | CHECKED_OUT
    private String latestAction;       // NONE | CLOCK_IN | CLOCK_OUT
    private Long attendanceId;
    private LocalDate workday;
    private LocalDateTime recordedAt;  // Worksite-local timestamp of latest saved punch
    private Instant recordedAtInstant; // UTC instant of latest saved punch (if available)
    private String worksite;           // Worksite snapshot recorded on the punch
    private String worksiteTimezone;
    private Instant lunchOut;
    private Instant returnAt;
    private Instant lunchDue;
    private boolean awaitingReturn;
    private boolean missingReturn;
    private LocalDateTime clockInTime;
    private LocalDateTime clockOutTime;
    private String source;
    private boolean openShift;
    private Instant scheduledEndAt;
    private boolean overdue;
    private boolean worksiteAssigned;
    private String assignedWorksiteName;
    private String message;
}

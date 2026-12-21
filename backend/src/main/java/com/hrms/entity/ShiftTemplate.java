package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.*;
import java.util.Arrays;

@Entity
@Table(name = "shift_templates")
@Getter @Setter
public class ShiftTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long siteId;
    private String name;
    private LocalTime startTime;
    private LocalTime endTime;
    private LocalTime lunchStart;
    private LocalTime lunchEnd;
    private int lateGrace = 15;
    private int checkoutGrace = 30;
    private boolean cutoffInclusive;
    private String weekdays;
    @Column(length = 4000)
    private String holidays = "";
    private BigDecimal regularRate;
    private BigDecimal weekendRate;
    private BigDecimal holidayRate;
    private Long createdBy;

    public void validate(LocalTime start, LocalTime end) {
        if (start == null || end == null || start.equals(end)
                || (lunchStart == null) != (lunchEnd == null)
                || (lunchStart != null && !(start.isBefore(lunchStart)
                    && lunchStart.isBefore(lunchEnd) && lunchEnd.isBefore(end)))) {
            throw new IllegalArgumentException("Choose distinct shift times. A lunch break must fall within a daytime shift.");
        }
    }

    public boolean holiday(LocalDate day) {
        return Arrays.asList(holidays.split(",")).contains(day.toString());
    }

    public boolean working(LocalDate day) {
        return !holiday(day) && weekdays.contains(String.valueOf(day.getDayOfWeek().getValue()));
    }

    public BigDecimal rate(LocalDate day) {
        if (holiday(day)) return holidayRate;
        return day.getDayOfWeek().getValue() >= 6 || !working(day) ? weekendRate : regularRate;
    }
}

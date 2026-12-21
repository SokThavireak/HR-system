package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.*;

@Entity
@Table(name = "staff_outings")
@Getter @Setter
public class Outing {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long siteId;
    private Long userId;
    private String employeeId;
    private LocalDate workday;
    private LocalTime departure;
    private LocalTime arrival;
    private String reason;
    private String status = "PENDING";
    private Long reviewerId;
    private Instant reviewedAt;
    private String note;
    @Version private Long version;
}

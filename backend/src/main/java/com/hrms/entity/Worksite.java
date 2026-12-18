package com.hrms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "worksites")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Worksite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 150)
    private String name;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Column(nullable = false)
    @Builder.Default
    private Double geofenceRadiusMeters = 100.0;

    @Column(nullable = false, length = 64)
    @Builder.Default
    private String timezone = "Asia/Phnom_Penh";

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    public java.time.ZoneId resolvedZoneId() {
        try {
            return timezone != null && !timezone.isBlank()
                ? java.time.ZoneId.of(timezone.trim())
                : java.time.ZoneId.of("Asia/Phnom_Penh");
        } catch (Exception ex) {
            return java.time.ZoneId.of("Asia/Phnom_Penh");
        }
    }

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}

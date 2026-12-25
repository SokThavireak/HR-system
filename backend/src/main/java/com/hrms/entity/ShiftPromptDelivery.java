package com.hrms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(
    name = "shift_prompt_deliveries",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_shift_prompt_user_day_type",
        columnNames = {"user_id", "workday", "prompt_type"}
    )
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShiftPromptDelivery {

    public enum PromptType { CHECK_IN, CHECK_OUT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false)
    private LocalDate workday;

    @Enumerated(EnumType.STRING)
    @Column(name = "prompt_type", nullable = false, length = 16)
    private PromptType promptType;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;
}

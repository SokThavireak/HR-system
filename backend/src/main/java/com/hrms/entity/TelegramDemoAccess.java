package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;

/** Provisioned outside the app. The grant survives ordinary bot logout. */
@Entity
@Table(name = "telegram_demo_access")
@Getter
public class TelegramDemoAccess {
    @Id
    private Long userId;

    @Column(nullable = false, unique = true)
    private Long telegramUserId;
}

package com.hrms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "telegram_account_links")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TelegramAccountLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(nullable = false, unique = true)
    private Long telegramUserId;

    @Column(length = 100)
    private String telegramUsername;

    @Column(nullable = false)
    private Instant linkedAt;

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    // Private chat state must survive cold starts and concurrent webhook deliveries.
    private Long lastMessageId;
    private Instant locationRequestedAt;
    private String pendingAction;

    public void clearLocationRequest() {
        locationRequestedAt = null;
        pendingAction = null;
    }

    @PrePersist
    protected void onCreate() {
        if (linkedAt == null) {
            linkedAt = Instant.now();
        }
    }
}

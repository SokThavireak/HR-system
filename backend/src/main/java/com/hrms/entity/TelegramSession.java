package com.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;

@Entity
@Table(name="telegram_sessions")
@Getter @NoArgsConstructor
public class TelegramSession {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(unique=true, nullable=false, length=64)
    private String proofHash;
    @Column(unique=true, nullable=false, length=64)
    private String sessionHash;
    private Long userId;
    private Long linkId;
    private Instant expiresAt;

    public TelegramSession(String proof, String session, TelegramAccountLink link, Instant expires) {
        proofHash = proof;
        sessionHash = session;
        userId = link.getUser().getId();
        linkId = link.getId();
        expiresAt = expires;
    }
}

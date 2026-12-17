package com.hrms.repository;

import com.hrms.entity.TelegramSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TelegramSessionRepository extends JpaRepository<TelegramSession, Long> {
    boolean existsByProofHash(String hash);
}

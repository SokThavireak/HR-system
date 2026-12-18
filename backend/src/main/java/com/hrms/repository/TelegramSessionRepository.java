package com.hrms.repository;

import com.hrms.entity.TelegramSession;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface TelegramSessionRepository extends JpaRepository<TelegramSession, Long> {
    boolean existsByProofHash(String hash);
    Optional<TelegramSession> findBySessionHash(String sessionHash);
}

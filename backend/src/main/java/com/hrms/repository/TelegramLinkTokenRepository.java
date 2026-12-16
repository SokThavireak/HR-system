package com.hrms.repository;

import com.hrms.entity.TelegramLinkToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TelegramLinkTokenRepository extends JpaRepository<TelegramLinkToken, Long> {

    @Query("select t.user.id from TelegramLinkToken t where t.tokenHash = :hash")
    Optional<Long> owner(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TelegramLinkToken t WHERE t.tokenHash = :tokenHash")
    Optional<TelegramLinkToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    List<TelegramLinkToken> findByUserIdAndUsedAtIsNull(Long userId);
}

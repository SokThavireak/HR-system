package com.hrms.repository;

import com.hrms.entity.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from Role r where r.name = ?1")
    Optional<Role> lockByName(Role.RoleName name);

    Optional<Role> findByName(Role.RoleName name);
}

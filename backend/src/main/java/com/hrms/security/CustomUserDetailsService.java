package com.hrms.security;

import com.hrms.entity.User;
import com.hrms.entity.Role.RoleName;
import com.hrms.service.SiteAccess;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    // Published portfolio credentials must never authenticate a writer or an unscoped viewer.
    private static final java.util.Map<String, RoleName> PORTFOLIO_LOGINS = java.util.Map.of(
        "super.viewer@demo.example", RoleName.ROLE_SUPER_ADMIN_VIEWER,
        "hr.viewer@demo.example", RoleName.ROLE_HR_VIEWER,
        "bot.employee@example.test", RoleName.ROLE_EMPLOYEE,
        "employee@demo.example", RoleName.ROLE_EMPLOYEE);

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
        RoleName portfolioRole = PORTFOLIO_LOGINS.get(user.getEmail().toLowerCase(java.util.Locale.ROOT));
        if (portfolioRole != null && (!SiteAccess.onlyRole(user, portfolioRole)
                || user.getWorksite() == null || !Boolean.TRUE.equals(user.getWorksite().getActive())
                || !"Demo HR Worksite".equals(user.getWorksite().getName()))) {
            throw new UsernameNotFoundException("Portfolio access unavailable");
        }
        if (user.getRoles().size() > 1 && user.getRoles().stream().anyMatch(role ->
                role.getName() == RoleName.ROLE_HR_VIEWER
                || role.getName() == RoleName.ROLE_SUPER_ADMIN_VIEWER)) {
            throw new UsernameNotFoundException("Viewer roles must be assigned separately");
        }
        boolean nonExpired = user.getAccessExpiresAt() == null
            || user.getAccessExpiresAt().isAfter(java.time.Instant.now());
        return new org.springframework.security.core.userdetails.User(
            user.getEmail(), user.getPassword(), user.getActive(),
            nonExpired, true, true,
            user.getRoles().stream()
                .map(r -> new SimpleGrantedAuthority(r.getName().name()))
                .collect(Collectors.toList())
        );
    }
}

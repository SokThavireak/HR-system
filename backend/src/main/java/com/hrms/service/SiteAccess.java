package com.hrms.service;

import com.hrms.entity.Role.RoleName;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SiteAccess {
    private final UserRepository users;
    private final WorksiteRepository worksites;
    private final HttpServletRequest request;

    public User actor() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return users.findByEmail(email)
            .filter(u -> Boolean.TRUE.equals(u.getActive()))
            .filter(u -> u.getAccessExpiresAt() == null || u.getAccessExpiresAt().isAfter(java.time.Instant.now()))
            .orElseThrow(() -> new AccessDeniedException("Active account required"));
    }

    public static boolean onlyRole(User user, RoleName role) {
        return user.getRoles().size() == 1 && user.getRoles().iterator().next().getName() == role;
    }

    // Private global viewers have no assignment. Assigned viewers can only read that site.
    public java.util.Optional<Worksite> superViewerSite() {
        User user = actor();
        if (!onlyRole(user, RoleName.ROLE_SUPER_ADMIN_VIEWER)) return java.util.Optional.empty();
        Worksite site = user.getWorksite();
        if (site != null && !Boolean.TRUE.equals(site.getActive())) {
            throw new AccessDeniedException("Inactive worksite");
        }
        return java.util.Optional.ofNullable(site);
    }

    public Worksite hrSite() {
        User actor = actor();
        String selected = request.getHeader("X-Worksite-Id");
        if (onlyRole(actor, RoleName.ROLE_SUPER_ADMIN) || onlyRole(actor, RoleName.ROLE_SUPER_ADMIN_VIEWER)) {
            try {
                Long siteId = Long.valueOf(selected);
                if (onlyRole(actor, RoleName.ROLE_SUPER_ADMIN_VIEWER) && actor.getWorksite() != null
                        && !actor.getWorksite().getId().equals(siteId)) {
                    throw new AccessDeniedException("Worksite outside viewer scope");
                }
                return worksites.findById(siteId)
                    .filter(site -> Boolean.TRUE.equals(site.getActive()))
                    .orElseThrow(() -> new AccessDeniedException("Select an active worksite"));
            } catch (NumberFormatException ex) {
                throw new AccessDeniedException("Select an active worksite");
            }
        }
        if (selected != null) throw new AccessDeniedException("Only Super Admin can select a worksite");
        Worksite site = actor.getWorksite();
        boolean siteRole = onlyRole(actor, RoleName.ROLE_HR_ADMIN) || onlyRole(actor, RoleName.ROLE_HR_VIEWER);
        if (!siteRole || site == null || !Boolean.TRUE.equals(site.getActive())) {
            throw new AccessDeniedException("An active HR site assignment is required");
        }
        return site;
    }

    public boolean attendanceViewer() {
        User user = actor();
        return onlyRole(user, RoleName.ROLE_HR_VIEWER) || onlyRole(user, RoleName.ROLE_SUPER_ADMIN_VIEWER);
    }

    // Attendance never inherits the global provisioning scope of the Super Admin console.
    public Worksite attendanceSite() {
        User user = actor();
        if (onlyRole(user, RoleName.ROLE_SUPER_ADMIN_VIEWER)) {
            Worksite assigned = user.getWorksite();
            if (assigned == null || !Boolean.TRUE.equals(assigned.getActive())) {
                throw new AccessDeniedException("Active viewer assignment required");
            }
            if (request.getHeader("X-Worksite-Id") == null) return assigned;
        }
        return hrSite();
    }

    public Long logSiteId() {
        User user = actor();
        if (onlyRole(user, RoleName.ROLE_SUPER_ADMIN)) {
            return request.getHeader("X-Worksite-Id") == null ? null : hrSite().getId();
        }
        return user.getWorksite() == null ? null : user.getWorksite().getId();
    }

    public User employee(Long id) {
        return requireEmployee(users.findById(id).orElseThrow(), hrSite().getId());
    }

    public static User requireEmployee(User user, Long siteId) {
        if (!onlyRole(user, RoleName.ROLE_EMPLOYEE) || user.getWorksite() == null
                || !siteId.equals(user.getWorksite().getId())) {
            throw new AccessDeniedException("Employee is outside your site");
        }
        return user;
    }
}

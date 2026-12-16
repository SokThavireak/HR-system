package com.hrms.service;

import com.hrms.entity.Role.RoleName;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SiteAccess {
    private final UserRepository users;

    public User actor() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return users.findByEmail(email).filter(u -> Boolean.TRUE.equals(u.getActive()))
            .orElseThrow(() -> new AccessDeniedException("Active account required"));
    }

    public static boolean onlyRole(User user, RoleName role) {
        return user.getRoles().size() == 1 && user.getRoles().iterator().next().getName() == role;
    }

    public Worksite hrSite() {
        User actor = actor();
        Worksite site = actor.getWorksite();
        if (!onlyRole(actor, RoleName.ROLE_HR_ADMIN) || site == null || !Boolean.TRUE.equals(site.getActive())) {
            throw new AccessDeniedException("An active HR site assignment is required");
        }
        return site;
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

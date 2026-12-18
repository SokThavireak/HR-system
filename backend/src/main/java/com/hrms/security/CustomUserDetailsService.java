package com.hrms.security;

import com.hrms.entity.User;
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

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
        if (user.getRoles().size() > 1 && user.getRoles().stream().anyMatch(role ->
                role.getName() == com.hrms.entity.Role.RoleName.ROLE_HR_VIEWER
                || role.getName() == com.hrms.entity.Role.RoleName.ROLE_SUPER_ADMIN_VIEWER)) {
            throw new UsernameNotFoundException("Viewer roles must be assigned separately");
        }
        return new org.springframework.security.core.userdetails.User(
            user.getEmail(), user.getPassword(), user.getActive(),
            true, true, true,
            user.getRoles().stream()
                .map(r -> new SimpleGrantedAuthority(r.getName().name()))
                .collect(Collectors.toList())
        );
    }
}

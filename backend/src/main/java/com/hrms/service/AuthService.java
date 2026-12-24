package com.hrms.service;

import com.hrms.dto.*;
import com.hrms.entity.User;
import com.hrms.repository.UserRepository;
import com.hrms.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final AuthenticationManager authManager;
    private final JwtUtil jwtUtil;

    @Transactional(readOnly = true)
    public AuthResponse login(AuthRequest req) {
        Authentication auth;
        try {
            auth = authManager.authenticate(
                new UsernamePasswordAuthenticationToken(req.getEmail(), req.getPassword()));
        } catch (AccountExpiredException ex) {
            throw new org.springframework.security.access.AccessDeniedException(
                "Account access has expired. Contact your Super Admin to approve and extend access.");
        }
        User user = userRepository.findByEmail(req.getEmail()).orElseThrow();
        var springUser = (org.springframework.security.core.userdetails.User) auth.getPrincipal();
        String token = jwtUtil.generateToken(springUser);
        return AuthResponse.fromUser(user, token);
    }

}

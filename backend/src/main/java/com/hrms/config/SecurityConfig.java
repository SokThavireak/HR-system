package com.hrms.config;

import com.hrms.security.CustomUserDetailsService;
import com.hrms.security.JwtAuthFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final CustomUserDetailsService userDetailsService;
    private final CorsConfigurationSource corsConfigurationSource;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.getWriter().write("{\"error\":\"Authentication required\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.getWriter().write("{\"error\":\"Access denied\"}");
                })
            )
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/telegram/webhook",
                    "/api/v1/telegram/mini-app/session", "/api/v1/telegram/mini-app/login",
                    "/api/v1/telegram/mini-app/corrections").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/telegram/mini-app/status",
                    "/api/v1/telegram/mini-app/history", "/api/v1/telegram/mini-app/corrections").permitAll()
                .requestMatchers("/api/v1/super-admin/excel/**").hasRole("SUPER_ADMIN")
                .requestMatchers("/api/v1/admin/excel/**").hasAnyRole("HR_ADMIN", "SUPER_ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/super-admin/**")
                    .hasAnyRole("SUPER_ADMIN", "SUPER_ADMIN_VIEWER")
                .requestMatchers("/api/v1/admin/shift-templates/**", "/api/v1/admin/outings/**",
                    "/api/v1/admin/missing-returns").hasAnyRole("HR_ADMIN", "SUPER_ADMIN")
                .requestMatchers("/api/v1/admin/overtime", "/api/v1/admin/overtime/**")
                    .hasAnyRole("HR_ADMIN", "SUPER_ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/admin/**", "/api/v1/activity/**")
                    .hasAnyRole("HR_ADMIN", "SUPER_ADMIN", "HR_VIEWER", "SUPER_ADMIN_VIEWER")
                .requestMatchers("/api/v1/super-admin/**").hasRole("SUPER_ADMIN")
                .requestMatchers("/api/v1/admin/**", "/api/v1/activity/**").hasAnyRole("HR_ADMIN", "SUPER_ADMIN")
                .requestMatchers("/api/v1/employee/**").hasRole("EMPLOYEE")
                .requestMatchers("/api/v1/auth/me").authenticated()
                .anyRequest().authenticated()
            )
            .userDetailsService(userDetailsService)
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration cfg) throws Exception {
        return cfg.getAuthenticationManager();
    }
}

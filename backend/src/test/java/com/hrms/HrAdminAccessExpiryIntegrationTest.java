package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import com.hrms.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class HrAdminAccessExpiryIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired WorksiteRepository sites;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;

    @Test
    void hrAdminExpiryRestrictsAccountUntilSuperAdminApprovesAndExtendsTime() throws Exception {
        Worksite site = sites.save(Worksite.builder()
            .name("Expiry Site")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        User superAdmin = users.save(User.builder()
            .employeeId("960001")
            .email("sa.expiry@example.test")
            .password("unused")
            .firstName("Super")
            .lastName("Expiry")
            .active(true)
            .roles(new HashSet<>(Set.of(roles.findByName(Role.RoleName.ROLE_SUPER_ADMIN).orElseThrow())))
            .build());
        String saToken = "Bearer " + jwt.generateToken(org.springframework.security.core.userdetails.User
            .withUsername(superAdmin.getEmail()).password("unused").authorities("ROLE_SUPER_ADMIN").build());

        // 1) Super Admin creates HR Admin with 7-day expiry
        String createdBody = mvc.perform(post("/api/v1/super-admin/hr-admins")
                .header("Authorization", saToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"firstName":"Temp","lastName":"HR","email":"temp.hr@example.test","password":"TempHrPassword123!","worksiteId":%d,"validDays":7}
                    """.formatted(site.getId())))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long hrId = json.readTree(createdBody).get("id").asLong();

        // 2) HR Admin logs in and accesses site endpoint successfully while unexpired
        String loginBody = mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"temp.hr@example.test","password":"TempHrPassword123!"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String hrToken = "Bearer " + json.readTree(loginBody).get("token").asText();

        mvc.perform(get("/api/v1/admin/users").header("Authorization", hrToken))
            .andExpect(status().isOk());

        // 3) Super Admin restricts / expires HR Admin account -> existing token and new login BOTH blocked!
        mvc.perform(put("/api/v1/super-admin/hr-admins/" + hrId + "/access")
                .header("Authorization", saToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"restrictNow":true}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.expired").value(true));

        mvc.perform(get("/api/v1/admin/users").header("Authorization", hrToken))
            .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"temp.hr@example.test","password":"TempHrPassword123!"}
                    """))
            .andExpect(status().isForbidden());

        // 4) Super Admin approves and adds +30 days -> HR Admin can log in and work again!
        mvc.perform(put("/api/v1/super-admin/hr-admins/" + hrId + "/access")
                .header("Authorization", saToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"extendDays":30}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.expired").value(false));

        String reloginBody = mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"temp.hr@example.test","password":"TempHrPassword123!"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String freshHrToken = "Bearer " + json.readTree(reloginBody).get("token").asText();

        mvc.perform(get("/api/v1/admin/users").header("Authorization", freshHrToken))
            .andExpect(status().isOk());

        // 5) Super Admin can remove expiry (unlimited)
        mvc.perform(put("/api/v1/super-admin/hr-admins/" + hrId + "/access")
                .header("Authorization", saToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"removeExpiry":true}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.expired").value(false))
            .andExpect(jsonPath("$.accessExpiresAt").doesNotExist());
    }
}

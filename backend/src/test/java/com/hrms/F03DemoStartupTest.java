package com.hrms;

import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.repository.DepartmentRepository;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:hrms_demo_startup;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.demo-seed.enabled=true"
})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class F03DemoStartupTest {

    @Autowired private RoleRepository roleRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void demoStartupSeedsRolesAndDemoDataWithoutSharedEmbeddedPasswords() {
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE)).isPresent();
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_HR_ADMIN)).isPresent();
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_HR_VIEWER)).isPresent();

        List<User> users = userRepo.findAll();
        assertThat(users).isNotEmpty();
        assertThat(deptRepo.count()).isGreaterThan(0);

        // No account uses the retired embedded passwords
        for (User u : users) {
            assertThat(passwordEncoder.matches("changeme", u.getPassword())).isFalse();
            assertThat(passwordEncoder.matches("123456789", u.getPassword())).isFalse();
        }

        // Every seeded user has a distinct password hash (no shared precomputed hash)
        Set<String> uniqueHashes = users.stream().map(User::getPassword).collect(Collectors.toSet());
        assertThat(uniqueHashes).hasSize(users.size());
    }
}

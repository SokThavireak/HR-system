package com.hrms;

import com.hrms.entity.Role;
import com.hrms.repository.DepartmentRepository;
import com.hrms.repository.LeaveRequestRepository;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:hrms_normal_startup;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.demo-seed.enabled=false"
})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class F03NormalStartupTest {

    @Autowired private RoleRepository roleRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private LeaveRequestRepository leaveRepo;

    @Test
    void normalStartupInitializesRequiredRolesWithoutCreatingDemoData() {
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE)).isPresent();
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_HR_ADMIN)).isPresent();
        assertThat(roleRepo.findByName(Role.RoleName.ROLE_HR_VIEWER)).isPresent();

        assertThat(userRepo.count()).isZero();
        assertThat(deptRepo.count()).isZero();
        assertThat(leaveRepo.count()).isZero();
    }
}

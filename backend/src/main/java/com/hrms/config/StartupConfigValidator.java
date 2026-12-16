package com.hrms.config;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Fails application startup early with a clear message when required database
 * or JWT configuration properties are missing or insecure. Never logs secret values.
 */
@Component
public class StartupConfigValidator implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final String LEGACY_LEAKED_JWT_SECRET =
        "hrms-demo-secret-key-must-be-at-least-256-bits-long-for-hs256-algorithm-ok";

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (environment == null) {
            return;
        }

        List<String> problems = new ArrayList<>();

        String dbUrl = environment.getProperty("spring.datasource.url");
        if (!StringUtils.hasText(dbUrl)) {
            problems.add("spring.datasource.url (SPRING_DATASOURCE_URL) is missing");
        }

        String dbUser = environment.getProperty("spring.datasource.username");
        if (!StringUtils.hasText(dbUser)) {
            problems.add("spring.datasource.username (SPRING_DATASOURCE_USERNAME) is missing");
        }

        String dbPassword = environment.getProperty("spring.datasource.password");
        if (!StringUtils.hasText(dbPassword)) {
            problems.add("spring.datasource.password (SPRING_DATASOURCE_PASSWORD) is missing");
        }

        String jwtSecret = environment.getProperty("app.jwt.secret");
        if (!StringUtils.hasText(jwtSecret)) {
            problems.add("app.jwt.secret (APP_JWT_SECRET) is missing");
        } else if (LEGACY_LEAKED_JWT_SECRET.equals(jwtSecret.trim())) {
            problems.add("app.jwt.secret (APP_JWT_SECRET) must not use the retired repository default");
        } else if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            problems.add("app.jwt.secret (APP_JWT_SECRET) must be at least 32 bytes for HS256");
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                "Application startup aborted due to missing or invalid required configuration: "
                    + String.join("; ", problems)
                    + ". Supply these values via environment variables or external configuration."
            );
        }
    }
}

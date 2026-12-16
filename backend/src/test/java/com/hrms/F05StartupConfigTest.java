package com.hrms;

import com.hrms.config.AppJwtProperties;
import com.hrms.config.StartupConfigValidator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class F05StartupConfigTest {

    @Test
    void failsClearlyWhenRequiredCredentialsAndJwtSecretAreMissing() {
        StartupConfigValidator validator = new StartupConfigValidator();
        validator.setEnvironment(new MockEnvironment());

        assertThatThrownBy(() -> validator.postProcessBeanFactory(null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("spring.datasource.url")
            .hasMessageContaining("spring.datasource.username")
            .hasMessageContaining("spring.datasource.password")
            .hasMessageContaining("app.jwt.secret");
    }

    @Test
    void failsWhenRetiredDefaultJwtSecretIsUsed() {
        MockEnvironment env = new MockEnvironment()
            .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/disposable_db")
            .withProperty("spring.datasource.username", "disposable_user")
            .withProperty("spring.datasource.password", "disposable_pass")
            .withProperty("app.jwt.secret", "hrms-demo-secret-key-must-be-at-least-256-bits-long-for-hs256-algorithm-ok");

        StartupConfigValidator validator = new StartupConfigValidator();
        validator.setEnvironment(env);

        assertThatThrownBy(() -> validator.postProcessBeanFactory(null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("retired repository default")
            .hasMessageNotContaining("hrms-demo-secret-key");
    }

    @Test
    void failsWhenJwtSecretIsTooShortAndDoesNotEchoSecret() {
        String shortSecret = "too-short-secret-value";
        MockEnvironment env = new MockEnvironment()
            .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/disposable_db")
            .withProperty("spring.datasource.username", "disposable_user")
            .withProperty("spring.datasource.password", "disposable_pass")
            .withProperty("app.jwt.secret", shortSecret);

        StartupConfigValidator validator = new StartupConfigValidator();
        validator.setEnvironment(env);

        assertThatThrownBy(() -> validator.postProcessBeanFactory(null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("at least 32 bytes")
            .hasMessageNotContaining(shortSecret);
    }

    @Test
    void passesWhenValidExternalConfigIsSuppliedAndRedactsToString() {
        MockEnvironment env = new MockEnvironment()
            .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/disposable_db")
            .withProperty("spring.datasource.username", "disposable_user")
            .withProperty("spring.datasource.password", "disposable_pass")
            .withProperty("app.jwt.secret", "external-ephemeral-jwt-secret-key-with-sufficient-entropy-12345");

        StartupConfigValidator validator = new StartupConfigValidator();
        validator.setEnvironment(env);
        assertThatCode(() -> validator.postProcessBeanFactory(null)).doesNotThrowAnyException();

        AppJwtProperties props = new AppJwtProperties();
        props.setSecret("super-sensitive-signing-key-never-log-me-0123456789");
        assertThat(props.toString()).doesNotContain("super-sensitive-signing-key");
        assertThat(props.toString()).contains("[REDACTED]");
    }
}

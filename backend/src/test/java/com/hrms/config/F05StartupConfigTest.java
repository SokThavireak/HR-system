package com.hrms.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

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
    void failsWhenRetiredDefaultJwtSecretIsUsed() throws Exception {
        String retired = UUID.randomUUID().toString();
        String fingerprint = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(retired.getBytes(StandardCharsets.UTF_8)));
        MockEnvironment env = new MockEnvironment()
            .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/disposable_db")
            .withProperty("spring.datasource.username", "disposable_user")
            .withProperty("spring.datasource.password", "disposable_pass")
            .withProperty("app.jwt.secret", retired);

        StartupConfigValidator validator = new StartupConfigValidator(fingerprint);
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
        String sensitive = UUID.randomUUID().toString();
        props.setSecret(sensitive);
        assertThat(props.toString()).doesNotContain(sensitive);
        assertThat(props.toString()).contains("[REDACTED]");
    }
}

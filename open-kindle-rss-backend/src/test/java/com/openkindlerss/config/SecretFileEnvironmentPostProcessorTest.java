package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class SecretFileEnvironmentPostProcessorTest {

    private final SecretFileEnvironmentPostProcessor processor = new SecretFileEnvironmentPostProcessor();

    @TempDir
    private Path tempDir;

    @Test
    void loadsPasswordFromFileAndStripsOnlyTrailingLineBreaks() throws IOException {
        Path secretFile = tempDir.resolve("db_password");
        Files.writeString(secretFile, "  p@ss word  \r\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", secretFile.toString());

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("SPRING_DATASOURCE_PASSWORD")).isEqualTo("  p@ss word  ");
        assertThat(environment.getPropertySources().contains(SecretFileEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
                .isTrue();
    }

    @Test
    void leavesEnvironmentUnchangedWhenNoSecretFileIsConfigured() {
        MockEnvironment environment = new MockEnvironment();

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("SPRING_DATASOURCE_PASSWORD")).isNull();
        assertThat(environment.getPropertySources().contains(SecretFileEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
                .isFalse();
    }

    @Test
    void leavesNonPlaceholderDirectSecretUntouched() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD", "direct-secret-value");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("SPRING_DATASOURCE_PASSWORD")).isEqualTo("direct-secret-value");
        assertThat(environment.getPropertySources().contains(SecretFileEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
                .isFalse();
    }

    @Test
    void rejectsPlaceholderDirectSecretWithoutLeakingValue() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD", " CHANGE-ME ");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD")
                .hasMessageNotContaining("CHANGE-ME");
    }

    @Test
    void rejectsPlaceholderSecretFileWithoutLeakingValue() throws IOException {
        Path secretFile = tempDir.resolve("placeholder-password");
        Files.writeString(secretFile, "change-me\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", secretFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD_FILE")
                .hasMessageNotContaining("change-me");
    }

    @Test
    void rejectsDirectVariableAndFileVariableTogetherWithoutLeakingValues() throws IOException {
        Path secretFile = tempDir.resolve("db_password");
        Files.writeString(secretFile, "file-secret-value\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD", "direct-secret-value");
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", secretFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD")
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD_FILE")
                .hasMessageNotContaining("direct-secret-value")
                .hasMessageNotContaining("file-secret-value");
    }

    @Test
    void rejectsMissingSecretFile() {
        Path missingFile = tempDir.resolve("missing-password");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", missingFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD_FILE");
    }

    @Test
    void rejectsEmptySecretFile() throws IOException {
        Path secretFile = tempDir.resolve("empty-password");
        Files.writeString(secretFile, "\r\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", secretFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void rejectsOversizedSecretFile() throws IOException {
        Path secretFile = tempDir.resolve("oversized-password");
        Files.write(secretFile, new byte[(int) SecretFileEnvironmentPostProcessor.MAX_SECRET_BYTES + 1]);
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SPRING_DATASOURCE_PASSWORD_FILE", secretFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exceeds");
    }

    @Test
    void ignoresFileVariablesOutsideTheAllowedSecretNames() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("APP_UNSUPPORTED_SECRET_FILE", tempDir.resolve("not-read").toString());

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("APP_UNSUPPORTED_SECRET")).isNull();
        assertThat(environment.getPropertySources().contains(SecretFileEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
                .isFalse();
    }

    @Test
    void loadsSmtpPasswordFromFile() throws IOException {
        Path secretFile = tempDir.resolve("smtp_password");
        Files.writeString(secretFile, "smtp-file-secret\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SMTP_PASSWORD_FILE", secretFile.toString());

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("SMTP_PASSWORD")).isEqualTo("smtp-file-secret");
    }

    @Test
    void rejectsSmtpDirectVariableAndFileTogetherWithoutLeakingValues() throws IOException {
        Path secretFile = tempDir.resolve("smtp_password");
        Files.writeString(secretFile, "file-secret-value\n");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("SMTP_PASSWORD", "direct-secret-value");
        environment.setProperty("SMTP_PASSWORD_FILE", secretFile.toString());

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SMTP_PASSWORD")
                .hasMessageContaining("SMTP_PASSWORD_FILE")
                .hasMessageNotContaining("direct-secret-value")
                .hasMessageNotContaining("file-secret-value");
    }
}

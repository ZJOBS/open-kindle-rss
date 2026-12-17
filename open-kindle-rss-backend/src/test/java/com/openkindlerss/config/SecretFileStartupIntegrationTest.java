package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.openkindlerss.OpenKindleRssApplication;
import com.openkindlerss.support.PostgresIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class SecretFileStartupIntegrationTest extends PostgresIntegrationTest {

    @TempDir
    private Path tempDir;

    @Test
    void startsApplicationWithDatabasePasswordLoadedFromSecretFile() throws IOException {
        Path secretFile = tempDir.resolve("db_password");
        String secretValue = "file-only-test-password";
        Files.writeString(secretFile, secretValue + "\n");

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(OpenKindleRssApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + jdbcUrl(),
                        "--spring.datasource.username=postgres",
                        "--SPRING_DATASOURCE_PASSWORD_FILE=" + secretFile)) {
            assertThat(context.getEnvironment().getProperty("SPRING_DATASOURCE_PASSWORD"))
                    .isEqualTo(secretValue);
            assertThat(context.getBean(HikariDataSource.class).getPassword()).isEqualTo(secretValue);
        }
    }
}

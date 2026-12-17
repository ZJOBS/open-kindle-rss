package com.openkindlerss.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Loads allowlisted secrets from {@code <NAME>_FILE} environment variables before the application context starts.
 * Only the variable names are included in error messages; secret contents are never logged.
 */
public class SecretFileEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "openKindleRssSecretFiles";
    static final long MAX_SECRET_BYTES = 64 * 1024L;

    private static final List<String> SECRET_PROPERTY_NAMES = List.of("SPRING_DATASOURCE_PASSWORD");
    private static final String PLACEHOLDER_SECRET = "change-me";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> secrets = new LinkedHashMap<>();
        for (String propertyName : SECRET_PROPERTY_NAMES) {
            String directValue = environment.getProperty(propertyName);
            if (directValue != null && !directValue.isBlank() && isPlaceholderSecret(directValue)) {
                throw new IllegalStateException(
                        propertyName + " must not use the example placeholder value");
            }

            String fileVariable = propertyName + "_FILE";
            String filePath = environment.getProperty(fileVariable);
            if (filePath == null || filePath.isBlank()) {
                continue;
            }

            if (directValue != null && !directValue.isBlank()) {
                throw new IllegalStateException(
                        "Both " + propertyName + " and " + fileVariable + " are set; configure only one");
            }

            String fileSecret = readSecret(fileVariable, filePath);
            if (isPlaceholderSecret(fileSecret)) {
                throw new IllegalStateException(
                        "Secret file referenced by " + fileVariable + " contains the example placeholder value");
            }
            secrets.put(propertyName, fileSecret);
        }

        if (!secrets.isEmpty()) {
            environment.getPropertySources()
                    .addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, secrets));
        }
    }

    private static boolean isPlaceholderSecret(String value) {
        return PLACEHOLDER_SECRET.equalsIgnoreCase(value.trim());
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    private static String readSecret(String fileVariable, String filePath) {
        try {
            Path path = Path.of(filePath);
            if (!Files.isRegularFile(path)) {
                throw new IllegalStateException(
                        "Secret file referenced by " + fileVariable + " is not a readable regular file");
            }
            if (Files.size(path) > MAX_SECRET_BYTES) {
                throw new IllegalStateException(
                        "Secret file referenced by " + fileVariable + " exceeds " + MAX_SECRET_BYTES + " bytes");
            }

            String value = stripTrailingLineBreaks(Files.readString(path, StandardCharsets.UTF_8));
            if (value.isEmpty()) {
                throw new IllegalStateException("Secret file referenced by " + fileVariable + " is empty");
            }
            return value;
        } catch (IOException | InvalidPathException exception) {
            throw new IllegalStateException("Unable to read secret file referenced by " + fileVariable, exception);
        }
    }

    private static String stripTrailingLineBreaks(String value) {
        int end = value.length();
        while (end > 0 && (value.charAt(end - 1) == '\n' || value.charAt(end - 1) == '\r')) {
            end--;
        }
        return value.substring(0, end);
    }
}

package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 最近备份时间可见性配置校验单元测试。
 */
class OperationsBackupPropertiesTest {

    @Test
    void defaultsAndBoundariesPassValidation() {
        OperationsBackupProperties defaults = new OperationsBackupProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.getStatusFile()).isEqualTo("data/runtime/last-backup-at");
        assertThat(defaults.getMaxAge()).isEqualTo(Duration.ofDays(7));

        OperationsBackupProperties lower = new OperationsBackupProperties();
        lower.setMaxAge(Duration.ofHours(1));
        assertThatCode(lower::validate).doesNotThrowAnyException();

        OperationsBackupProperties upper = new OperationsBackupProperties();
        upper.setMaxAge(Duration.ofDays(365));
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidStatusFilePathsAreRejected() {
        for (String invalid : new String[] {null, "", "   ", "/tmp/" + "a".repeat(1021), "/tmp/a\u0000b"}) {
            OperationsBackupProperties properties = new OperationsBackupProperties();
            properties.setStatusFile(invalid);
            assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("operations.backup.status-file");
        }
    }

    @Test
    void invalidMaxAgeIsRejected() {
        OperationsBackupProperties nullAge = new OperationsBackupProperties();
        nullAge.setMaxAge(null);
        assertThatThrownBy(nullAge::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("operations.backup.max-age");

        OperationsBackupProperties tooShort = new OperationsBackupProperties();
        tooShort.setMaxAge(Duration.ofMinutes(59));
        assertThatThrownBy(tooShort::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("operations.backup.max-age");

        OperationsBackupProperties tooLong = new OperationsBackupProperties();
        tooLong.setMaxAge(Duration.ofDays(365).plusSeconds(1));
        assertThatThrownBy(tooLong::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("operations.backup.max-age");
    }
}

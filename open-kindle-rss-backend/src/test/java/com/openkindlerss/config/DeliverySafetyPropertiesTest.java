package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 自动投递安全门控实例标记文件配置校验单元测试。
 */
class DeliverySafetyPropertiesTest {

    @Test
    void defaultAndCustomMarkerPathsPassValidation() {
        DeliverySafetyProperties defaults = new DeliverySafetyProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.getInstanceMarkerFile()).isEqualTo("data/runtime/instance-token");

        DeliverySafetyProperties custom = new DeliverySafetyProperties();
        custom.setInstanceMarkerFile("/var/lib/open-kindle-rss/runtime/instance-token");
        assertThatCode(custom::validate).doesNotThrowAnyException();
    }

    @Test
    void blankNullOversizedOrNulMarkerPathsAreRejected() {
        for (String invalid : new String[] {null, "", "   ", "/tmp/" + "a".repeat(1021), "/tmp/a\u0000b"}) {
            DeliverySafetyProperties properties = new DeliverySafetyProperties();
            properties.setInstanceMarkerFile(invalid);
            assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("delivery.safety.instance-marker-file");
        }
    }
}

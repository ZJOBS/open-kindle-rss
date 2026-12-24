package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * 投递配置启动范围校验单元测试。
 */
class DeliveryPropertiesTest {

    @Test
    void defaultAndBoundaryValuesPassValidation() {
        DeliveryProperties defaults = new DeliveryProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();

        DeliveryProperties lower = properties(1, 1, 1024L);
        assertThatCode(lower::validate).doesNotThrowAnyException();

        DeliveryProperties upper = properties(100, 5000, 104_857_600L);
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidValuesAreRejected() {
        assertThatThrownBy(() -> properties(0, 500, 1024L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-items");
        assertThatThrownBy(() -> properties(101, 500, 1024L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-items");
        assertThatThrownBy(() -> properties(20, 0, 1024L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-candidates");
        assertThatThrownBy(() -> properties(20, 5001, 1024L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-candidates");
        assertThatThrownBy(() -> properties(20, 19, 1024L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-candidates");
        assertThatThrownBy(() -> properties(20, 500, 1023L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-epub-bytes");
        assertThatThrownBy(() -> properties(20, 500, 104_857_601L).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-epub-bytes");
    }

    @Test
    void batchPaginationAndLeaseValuesAreValidated() {
        DeliveryProperties zeroDefault = new DeliveryProperties();
        zeroDefault.setBatchPageSizeDefault(0);
        assertThatThrownBy(zeroDefault::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-page-size-default");

        DeliveryProperties zeroMax = new DeliveryProperties();
        zeroMax.setBatchPageSizeMax(0);
        assertThatThrownBy(zeroMax::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-page-size-max");

        DeliveryProperties defaultExceedsMax = new DeliveryProperties();
        defaultExceedsMax.setBatchPageSizeDefault(50);
        defaultExceedsMax.setBatchPageSizeMax(20);
        assertThatThrownBy(defaultExceedsMax::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("batch-page-size-default");

        DeliveryProperties tooShortLease = new DeliveryProperties();
        tooShortLease.setBuildLeaseDuration(Duration.ofSeconds(9));
        assertThatThrownBy(tooShortLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("build-lease-duration");

        DeliveryProperties tooLongLease = new DeliveryProperties();
        tooLongLease.setBuildLeaseDuration(Duration.ofHours(2));
        assertThatThrownBy(tooLongLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("build-lease-duration");

        DeliveryProperties nullLease = new DeliveryProperties();
        nullLease.setBuildLeaseDuration(null);
        assertThatThrownBy(nullLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("build-lease-duration");

        DeliveryProperties tooShortSendLease = new DeliveryProperties();
        tooShortSendLease.setSendLeaseDuration(Duration.ofSeconds(9));
        assertThatThrownBy(tooShortSendLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("send-lease-duration");

        DeliveryProperties tooLongSendLease = new DeliveryProperties();
        tooLongSendLease.setSendLeaseDuration(Duration.ofHours(2));
        assertThatThrownBy(tooLongSendLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("send-lease-duration");

        DeliveryProperties nullSendLease = new DeliveryProperties();
        nullSendLease.setSendLeaseDuration(null);
        assertThatThrownBy(nullSendLease::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("send-lease-duration");

        DeliveryProperties blankArtifactDirectory = new DeliveryProperties();
        blankArtifactDirectory.setArtifactDirectory(" ");
        assertThatThrownBy(blankArtifactDirectory::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("artifact-directory");

        DeliveryProperties nullArtifactDirectory = new DeliveryProperties();
        nullArtifactDirectory.setArtifactDirectory(null);
        assertThatThrownBy(nullArtifactDirectory::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("artifact-directory");
    }

    private static DeliveryProperties properties(int maxItems, int maxCandidates, long maxEpubBytes) {
        DeliveryProperties properties = new DeliveryProperties();
        properties.setMaxItems(maxItems);
        properties.setMaxCandidates(maxCandidates);
        properties.setMaxEpubBytes(maxEpubBytes);
        return properties;
    }
}

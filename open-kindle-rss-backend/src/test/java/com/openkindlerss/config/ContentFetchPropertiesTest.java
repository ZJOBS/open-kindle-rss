package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 正文抓取配置及图片限制边界校验单元测试。
 */
class ContentFetchPropertiesTest {

    @Test
    void defaultAndBoundaryValuesPassValidation() {
        ContentFetchProperties defaults = new ContentFetchProperties();
        assertThatCode(defaults::validate).doesNotThrowAnyException();
        assertThat(defaults.isImagesEnabled()).isTrue();
        assertThat(defaults.getMaxImagesPerArticle()).isEqualTo(8);
        assertThat(defaults.getMaxImageBytes()).isEqualTo(2_097_152);
        assertThat(defaults.getMaxTotalImageBytesPerArticle()).isEqualTo(6_291_456);
        assertThat(defaults.getMaxImagePixels()).isEqualTo(16_000_000L);

        ContentFetchProperties lower = new ContentFetchProperties();
        lower.setMaxImagesPerArticle(1);
        lower.setMaxImageBytes(1_024);
        lower.setMaxTotalImageBytesPerArticle(1_024);
        lower.setMaxImagePixels(1);
        assertThatCode(lower::validate).doesNotThrowAnyException();

        ContentFetchProperties upper = new ContentFetchProperties();
        upper.setMaxImagesPerArticle(50);
        upper.setMaxImageBytes(2_097_152);
        upper.setMaxTotalImageBytesPerArticle(67_108_864);
        upper.setMaxImagePixels(100_000_000L);
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidImageSettingsAreRejected() {
        ContentFetchProperties tooMany = new ContentFetchProperties();
        tooMany.setMaxImagesPerArticle(0);
        assertThatThrownBy(tooMany::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-images-per-article");

        ContentFetchProperties tooFew = new ContentFetchProperties();
        tooFew.setMaxImagesPerArticle(51);
        assertThatThrownBy(tooFew::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-images-per-article");

        ContentFetchProperties smallBytes = new ContentFetchProperties();
        smallBytes.setMaxImageBytes(1_023);
        assertThatThrownBy(smallBytes::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-image-bytes");

        ContentFetchProperties largeBytes = new ContentFetchProperties();
        largeBytes.setMaxImageBytes(2_097_153);
        assertThatThrownBy(largeBytes::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-image-bytes");

        ContentFetchProperties smallTotal = new ContentFetchProperties();
        smallTotal.setMaxTotalImageBytesPerArticle(2_000);
        assertThatThrownBy(smallTotal::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-total-image-bytes-per-article");

        ContentFetchProperties largeTotal = new ContentFetchProperties();
        largeTotal.setMaxTotalImageBytesPerArticle(67_108_865);
        assertThatThrownBy(largeTotal::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-total-image-bytes-per-article");

        ContentFetchProperties pixels = new ContentFetchProperties();
        pixels.setMaxImagePixels(0);
        assertThatThrownBy(pixels::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-image-pixels");
    }
}

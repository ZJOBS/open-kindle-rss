package com.openkindlerss.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * EPUB 生成限制配置边界校验单元测试。
 */
class EpubPropertiesTest {

    @Test
    void defaultAndBoundaryValuesPassValidation() {
        assertThatCode(new EpubProperties()::validate).doesNotThrowAnyException();

        EpubProperties lower = new EpubProperties();
        lower.setMaxChapterChars(4_096);
        lower.setMaxZipEntries(20);
        assertThatCode(lower::validate).doesNotThrowAnyException();

        EpubProperties upper = new EpubProperties();
        upper.setMaxChapterChars(1_000_000);
        upper.setMaxZipEntries(10_000);
        assertThatCode(upper::validate).doesNotThrowAnyException();
    }

    @Test
    void invalidValuesAreRejected() {
        EpubProperties tooSmallChapter = new EpubProperties();
        tooSmallChapter.setMaxChapterChars(4_095);
        assertThatThrownBy(tooSmallChapter::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-chapter-chars");

        EpubProperties tooLargeChapter = new EpubProperties();
        tooLargeChapter.setMaxChapterChars(1_000_001);
        assertThatThrownBy(tooLargeChapter::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-chapter-chars");

        EpubProperties tooFewEntries = new EpubProperties();
        tooFewEntries.setMaxZipEntries(19);
        assertThatThrownBy(tooFewEntries::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-zip-entries");

        EpubProperties tooManyEntries = new EpubProperties();
        tooManyEntries.setMaxZipEntries(10_001);
        assertThatThrownBy(tooManyEntries::validate)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max-zip-entries");
    }
}

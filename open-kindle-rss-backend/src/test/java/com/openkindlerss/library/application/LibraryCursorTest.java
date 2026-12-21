package com.openkindlerss.library.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LibraryCursorTest {

    @Test
    void encodesAndDecodesSortKey() {
        Instant timestamp = Instant.parse("2026-01-02T03:04:05.123456Z");
        UUID id = UUID.randomUUID();
        LibraryCursor cursor = new LibraryCursor(timestamp, id);

        LibraryCursor decoded = LibraryCursor.decode(cursor.encode());

        assertThat(decoded).isEqualTo(cursor);
    }

    @Test
    void rejectsMalformedOrOversizedCursor() {
        assertInvalid(null);
        assertInvalid(" ");
        assertInvalid("not-base64");
        assertInvalid("a".repeat(513));
        assertInvalid("bm90LWEtY3Vyc29y");
    }

    private static void assertInvalid(String encoded) {
        assertThatThrownBy(() -> LibraryCursor.decode(encoded))
            .isInstanceOf(ApiException.class)
            .extracting(exception -> ((ApiException) exception).getCode())
            .isEqualTo("INVALID_CURSOR");
    }
}

package com.openkindlerss.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogCursorTest {

    @Test
    void roundTripsTimestampAndUuid() {
        CatalogCursor cursor = new CatalogCursor(
                Instant.parse("2026-12-18T01:02:03.123456Z"), UUID.randomUUID());

        CatalogCursor decoded = CatalogCursor.decode(cursor.encode());

        assertThat(decoded).isEqualTo(cursor);
    }

    @Test
    void rejectsMalformedOrOversizedCursor() {
        assertInvalid("not-base64!!");
        assertInvalid("");
        assertInvalid("a".repeat(513));
        assertInvalid(java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("missing-separator".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static void assertInvalid(String encoded) {
        assertThatThrownBy(() -> CatalogCursor.decode(encoded))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> assertThat(((ApiException) exception).getCode())
                        .isEqualTo("INVALID_CURSOR"));
    }
}

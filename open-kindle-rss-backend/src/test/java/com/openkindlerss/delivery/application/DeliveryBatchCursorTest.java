package com.openkindlerss.delivery.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openkindlerss.common.web.ApiException;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 批次列表游标编解码单元测试。
 */
class DeliveryBatchCursorTest {

    @Test
    void roundTripsSortKeyAndRejectsMalformedInput() {
        DeliveryBatchCursor cursor = new DeliveryBatchCursor(
            Instant.parse("2026-12-21T08:30:15.123456Z"), UUID.randomUUID());
        String encoded = cursor.encode();
        assertThat(DeliveryBatchCursor.decode(encoded)).isEqualTo(cursor);

        for (String invalid : new String[] {null, "", " ", "not-base64!!", encodeRaw("bad")}) {
            assertThatThrownBy(() -> DeliveryBatchCursor.decode(invalid))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException apiException = (ApiException) exception;
                    assertThat(apiException.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiException.getCode()).isEqualTo("INVALID_CURSOR");
                });
        }
    }

    private static String encodeRaw(String raw) {
        return java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}

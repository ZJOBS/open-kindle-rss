package com.openkindlerss.identity.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CsrfTokensTest {

    @Test
    void derivationIsDeterministicAndBoundToSessionToken() {
        String first = CsrfTokens.derive("session-token-a");
        String repeated = CsrfTokens.derive("session-token-a");
        String other = CsrfTokens.derive("session-token-b");

        assertThat(first)
                .isNotBlank()
                .isEqualTo(repeated)
                .isNotEqualTo(other)
                .doesNotContain("session-token-a");
        assertThat(CsrfTokens.matches(first, first)).isTrue();
        assertThat(CsrfTokens.matches(first, other)).isFalse();
    }

    @Test
    void matchesRejectsNullOrBlankValues() {
        String expected = CsrfTokens.derive("session-token");

        assertThat(CsrfTokens.matches(expected, null)).isFalse();
        assertThat(CsrfTokens.matches(expected, " ")).isFalse();
        assertThat(CsrfTokens.matches(null, expected)).isFalse();
    }

    @Test
    void blankSessionTokenIsRejected() {
        assertThatThrownBy(() -> CsrfTokens.derive(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CsrfTokens.derive(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

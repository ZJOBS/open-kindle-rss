package com.openkindlerss.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EmailAddressTest {

    @Test
    void trimsInputAndLowercasesOnlyTheDomain() {
        EmailAddress address = EmailAddress.parse("  Alice.Smith+tag@Example.COM\r\n").orElseThrow();

        assertThat(address.value()).isEqualTo("Alice.Smith+tag@example.com");
    }

    @Test
    void preservesLocalPartDotsAndPlusTags() {
        assertThat(EmailAddress.parse("a.b+c@example.com")).get().extracting(EmailAddress::value)
                .isEqualTo("a.b+c@example.com");
    }

    @Test
    void rejectsInvalidAddresses() {
        assertThat(EmailAddress.parse(null)).isEmpty();
        assertThat(EmailAddress.parse("  ")).isEmpty();
        assertThat(EmailAddress.parse("missing-at.example.com")).isEmpty();
        assertThat(EmailAddress.parse("a@@example.com")).isEmpty();
        assertThat(EmailAddress.parse("a@b@example.com")).isEmpty();
        assertThat(EmailAddress.parse("a@localhost")).isEmpty();
        assertThat(EmailAddress.parse("a b@example.com")).isEmpty();
        assertThat(EmailAddress.parse("a@")).isEmpty();
        assertThat(EmailAddress.parse("@" + "example.com")).isEmpty();
        assertThat(EmailAddress.parse("a".repeat(65) + "@example.com")).isEmpty();
        assertThat(EmailAddress.parse("a@" + "b".repeat(250) + ".com")).isEmpty();
        assertThat(EmailAddress.parse("a".repeat(310) + "@example.com")).isEmpty();
    }

    @Test
    void stringRepresentationDoesNotExposeAddress() {
        EmailAddress address = EmailAddress.parse("private@example.com").orElseThrow();

        assertThat(address.toString()).isEqualTo("EmailAddress[redacted]").doesNotContain("private@example.com");
    }
}

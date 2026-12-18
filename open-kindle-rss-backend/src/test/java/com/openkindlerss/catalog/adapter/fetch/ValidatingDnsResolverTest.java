package com.openkindlerss.catalog.adapter.fetch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ValidatingDnsResolverTest {

    @Test
    void returnsPublicAddressesAndBlocksPrivateResolutionChanges() throws Exception {
        ValidatingDnsResolver resolver = new ValidatingDnsResolver(host -> switch (host) {
            case "public.example" -> List.of(InetAddress.getByName("93.184.216.34"));
            case "rebound.example" -> List.of(InetAddress.getByName("127.0.0.1"));
            case "mixed.example" -> List.of(
                    InetAddress.getByName("93.184.216.34"),
                    InetAddress.getByName("192.168.1.10"));
            default -> throw new UnknownHostException(host);
        });

        assertThat(resolver.resolve("public.example"))
                .extracting(InetAddress::getHostAddress)
                .containsExactly("93.184.216.34");
        assertThat(resolver.resolveCanonicalHostname("public.example")).isEqualTo("public.example");
        assertThatThrownBy(() -> resolver.resolve("rebound.example"))
                .isInstanceOf(BlockedAddressException.class);
        assertThatThrownBy(() -> resolver.resolve("mixed.example"))
                .isInstanceOf(BlockedAddressException.class);
    }
}

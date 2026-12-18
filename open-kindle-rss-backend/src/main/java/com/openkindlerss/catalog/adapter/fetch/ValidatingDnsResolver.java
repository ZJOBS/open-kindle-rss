package com.openkindlerss.catalog.adapter.fetch;

import com.openkindlerss.catalog.application.HostResolver;
import com.openkindlerss.catalog.application.PublicAddressPolicy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

import org.apache.hc.client5.http.DnsResolver;

/**
 * Apache HttpClient 的 DNS 解析器：在实际建立连接时再次校验目标地址。
 *
 * <p>这样即使预校验与连接之间发生 DNS rebinding，连接仍会因解析到非公网地址而失败。
 */
class ValidatingDnsResolver implements DnsResolver {

    private final HostResolver hostResolver;

    ValidatingDnsResolver(HostResolver hostResolver) {
        this.hostResolver = hostResolver;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        List<InetAddress> addresses = hostResolver.resolve(host);
        InetAddress[] result = addresses.toArray(InetAddress[]::new);
        for (InetAddress address : result) {
            if (!PublicAddressPolicy.isPublic(address)) {
                throw new BlockedAddressException(host);
            }
        }
        return result;
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        // 不执行反向 DNS，避免额外解析和潜在阻塞。
        return host;
    }
}

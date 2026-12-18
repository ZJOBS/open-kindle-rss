package com.openkindlerss.catalog.application;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * 判断 IP 地址是否属于允许访问的公网单播范围。
 *
 * <p>策略采用默认拒绝：loopback、私网、链路本地、CGNAT、组播、保留/文档网段和
 * 云元数据地址全部视为不可访问。IPv4-mapped IPv6 会按其内嵌 IPv4 地址重新判断。
 */
public final class PublicAddressPolicy {

    private PublicAddressPolicy() {
    }

    /** 地址是否可被 Feed 抓取访问。 */
    public static boolean isPublic(InetAddress address) {
        if (address == null
                || address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address || bytes.length == 4) {
            return isPublicIpv4(bytes);
        }
        if (address instanceof Inet6Address || bytes.length == 16) {
            return isPublicIpv6(bytes);
        }
        return false;
    }

    private static boolean isPublicIpv4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        int third = bytes[2] & 0xff;

        if (first == 0 || first == 10 || first == 127) {
            return false;
        }
        if (first == 100 && second >= 64 && second <= 127) {
            // 100.64.0.0/10 运营商级 NAT。
            return false;
        }
        if (first == 169 && second == 254) {
            // 链路本地，包括 169.254.169.254 云元数据地址。
            return false;
        }
        if (first == 172 && second >= 16 && second <= 31) {
            return false;
        }
        if (first == 192 && second == 168) {
            return false;
        }
        if (first == 192 && second == 0 && (third == 0 || third == 2)) {
            // 192.0.0.0/24、192.0.2.0/24。
            return false;
        }
        if (first == 192 && second == 88 && third == 99) {
            // 192.88.99.0/24 6to4 中继任播。
            return false;
        }
        if (first == 198 && (second == 18 || second == 19)) {
            // 198.18.0.0/15 基准测试网段。
            return false;
        }
        if (first == 198 && second == 51 && third == 100) {
            return false;
        }
        if (first == 203 && second == 0 && third == 113) {
            return false;
        }
        // 224.0.0.0/4 组播、240.0.0.0/4 保留和 255.255.255.255。
        return first < 224;
    }

    private static boolean isPublicIpv6(byte[] bytes) {
        if (isAllZero(bytes, 0, 10)
                && (bytes[10] & 0xff) == 0xff
                && (bytes[11] & 0xff) == 0xff) {
            // IPv4-mapped IPv6：::ffff:a.b.c.d。
            return isPublicIpv4(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]});
        }
        if (isAllZero(bytes, 0, 12)) {
            // IPv4-compatible IPv6（已废弃）和 ::、::1。
            return isPublicIpv4(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]});
        }
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if ((first & 0xfe) == 0xfc) {
            // fc00::/7 唯一本地地址。
            return false;
        }
        if (first == 0xfe && (second & 0xc0) == 0x80) {
            // fe80::/10 链路本地。
            return false;
        }
        if (first == 0xff) {
            // ff00::/8 组播。
            return false;
        }
        if (first == 0x20 && second == 0x01
                && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8) {
            // 2001:db8::/32 文档网段。
            return false;
        }
        if (first == 0x20 && second == 0x01
                && (bytes[2] & 0xff) == 0x00 && (bytes[3] & 0xff) == 0x00) {
            // 2001::/32 Teredo，可能内嵌私有地址。
            return false;
        }
        if (first == 0x20 && second == 0x02) {
            // 2002::/16 6to4，可能内嵌私有地址。
            return false;
        }
        if (first == 0x00 && second == 0x64
                && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
            // 64:ff9b::/96 NAT64，可能映射到私网。
            return false;
        }
        if (first == 0x3f
                && second == 0xff
                && (bytes[2] & 0xff) == 0xff
                && (bytes[3] & 0xf0) == 0xf0) {
            // 3fff::/20 文档网段。
            return false;
        }
        return true;
    }

    private static boolean isAllZero(byte[] bytes, int from, int to) {
        for (int index = from; index < to; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return true;
    }
}

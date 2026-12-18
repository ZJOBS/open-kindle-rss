package com.openkindlerss.catalog.adapter.fetch;

import java.net.UnknownHostException;

/**
 * 连接时 DNS 解析结果落在非公网范围时抛出的内部异常，用于把 SSRF 拦截与普通 DNS 失败区分开。
 */
class BlockedAddressException extends UnknownHostException {

    BlockedAddressException(String host) {
        super("Blocked non-public address for host " + host);
    }
}

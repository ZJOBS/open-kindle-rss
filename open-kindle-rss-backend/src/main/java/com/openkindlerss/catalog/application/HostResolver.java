package com.openkindlerss.catalog.application;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/**
 * 主机名解析端口，便于对 SSRF 策略做确定性单元测试。
 * @author zhangjie
 */
public interface HostResolver {

    /**
     * 解析主机名；IP 字面量直接返回。
     */
    List<InetAddress> resolve(String host) throws UnknownHostException;
}

package com.openkindlerss.catalog.adapter.fetch;

import com.openkindlerss.catalog.application.HostResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

/**
 * 基于系统 DNS 的主机解析器，并对解析调用施加超时，避免畸形 DNS 长时间阻塞请求线程。
 *
 * @author zhangjie
 */
@Component
public class SystemHostResolver implements HostResolver {

    private static final long DNS_TIMEOUT_SECONDS = 3;

    private static final ExecutorService DNS_EXECUTOR = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "feed-dns-resolver");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public List<InetAddress> resolve(String host) throws UnknownHostException {
        Future<List<InetAddress>> future =
            DNS_EXECUTOR.submit(() -> List.of(InetAddress.getAllByName(host)));
        try {
            return future.get(DNS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw new UnknownHostException(host);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof UnknownHostException unknownHostException) {
                throw unknownHostException;
            }
            throw new UnknownHostException(host);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new UnknownHostException(host);
        }
    }
}

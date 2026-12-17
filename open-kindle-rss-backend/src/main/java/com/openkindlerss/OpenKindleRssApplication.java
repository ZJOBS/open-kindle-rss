package com.openkindlerss;

import com.google.common.base.Stopwatch;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.concurrent.TimeUnit;

/**
 * @author zhangjie
 */
@SpringBootApplication
public class OpenKindleRssApplication {

    public static void main(String[] args) {
        Stopwatch watch = Stopwatch.createStarted();
        SpringApplication.run(OpenKindleRssApplication.class, args);
        System.out.println("启动完成,花费：" + watch.elapsed(TimeUnit.MILLISECONDS) + "毫秒");
    }
}

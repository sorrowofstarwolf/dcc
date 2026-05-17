package com.cmb.dcc.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class ExecutorConfig {

    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor chunkExecutor(AppProperties appProperties) {
        int workers = appProperties.getExecutor().getWorkers();
        // chunk 线程池只负责计算，不直接承担 HTTP 请求线程的压力。
        return new ThreadPoolExecutor(
                workers,
                workers,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                namedFactory("chunk-worker-")
        );
    }

    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor heavyJobExecutor(AppProperties appProperties) {
        int activeHeavyJobs = Math.max(1, appProperties.getExecutor().getActiveHeavyJobs());
        // 重任务线程池只负责少量完整请求，数量严格受 activeHeavyJobs 控制。
        return new ThreadPoolExecutor(
                activeHeavyJobs,
                activeHeavyJobs,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                namedFactory("heavy-job-worker-")
        );
    }

    @Bean
    public Semaphore activeHeavyJobSlots(AppProperties appProperties) {
        // 使用公平信号量，尽量按排队顺序放行重任务。
        return new Semaphore(Math.max(1, appProperties.getExecutor().getActiveHeavyJobs()), true);
    }

    @Bean
    public BlockingQueue<Runnable> jobQueue(AppProperties appProperties) {
        // 使用有界队列，避免请求无限堆积导致内存失控。
        return new LinkedBlockingQueue<>(appProperties.getExecutor().getQueueCapacity());
    }

    private ThreadFactory namedFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName(prefix + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}

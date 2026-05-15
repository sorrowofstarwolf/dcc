package com.cmb.dcc.monitor;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class MetricsService {
    private final AtomicInteger activeJobs = new AtomicInteger();
    private final AtomicInteger queueSize = new AtomicInteger();
    private final AtomicLong heapUsedMb = new AtomicLong();
    private final Counter requestCounter;
    private final Counter failedCounter;
    private final Timer latencyTimer;
    private final MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();

    public MetricsService(MeterRegistry meterRegistry) {
        // 指标命名尽量贴近 opti.md，便于后续接 Prometheus/Grafana。
        this.requestCounter = Counter.builder("dcc_request_total").register(meterRegistry);
        this.failedCounter = Counter.builder("dcc_request_failed_total").register(meterRegistry);
        this.latencyTimer = Timer.builder("dcc_request_latency_ms").register(meterRegistry);
        Gauge.builder("dcc_active_jobs", activeJobs, AtomicInteger::get).register(meterRegistry);
        Gauge.builder("dcc_job_queue_size", queueSize, AtomicInteger::get).register(meterRegistry);
        Gauge.builder("dcc_heap_used_mb", heapUsedMb, AtomicLong::get).register(meterRegistry);
    }

    public void jobStarted() {
        requestCounter.increment();
        activeJobs.incrementAndGet();
        refreshHeap();
    }

    public void jobSucceeded(JobMetrics metrics) {
        latencyTimer.record(metrics.getTotalMs(), TimeUnit.MILLISECONDS);
        refreshHeap();
    }

    public void jobFailed(JobMetrics metrics) {
        failedCounter.increment();
        latencyTimer.record(metrics.getTotalMs(), TimeUnit.MILLISECONDS);
        refreshHeap();
    }

    public void jobFinished(int currentQueueSize) {
        activeJobs.decrementAndGet();
        queueSize.set(currentQueueSize);
        refreshHeap();
    }

    public void updateQueueSize(int currentQueueSize) {
        queueSize.set(currentQueueSize);
    }

    private void refreshHeap() {
        // 这里记录堆占用的 MB 值，用于观察是否出现明显的内存抖动。
        long usedMb = memoryMXBean.getHeapMemoryUsage().getUsed() / (1024 * 1024);
        heapUsedMb.set(usedMb);
    }
}

package com.cmb.dcc.service;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.EncryptRequest;
import com.cmb.dcc.model.JobState;
import com.cmb.dcc.model.JobStatusView;
import com.cmb.dcc.monitor.JobMetrics;
import com.cmb.dcc.monitor.MetricsService;
import com.cmb.dcc.monitor.SlowReasonAnalyzer;
import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Service
public class EncryptService {
    private static final Logger log = LoggerFactory.getLogger(EncryptService.class);

    private final DatasetLoader datasetLoader;
    private final ChunkedExecutor chunkedExecutor;
    private final CsvOutputWriter csvOutputWriter;
    private final BlockingQueue<Runnable> jobQueue;
    private final ThreadPoolExecutor heavyJobExecutor;
    private final Semaphore activeHeavyJobSlots;
    private final AppProperties appProperties;
    private final MetricsService metricsService;
    private final SlowReasonAnalyzer slowReasonAnalyzer;
    private final ConcurrentHashMap<String, JobMetrics> jobs = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final List<Thread> workerThreads = new ArrayList<>();

    public EncryptService(DatasetLoader datasetLoader, ChunkedExecutor chunkedExecutor, CsvOutputWriter csvOutputWriter,
                          BlockingQueue<Runnable> jobQueue, ThreadPoolExecutor heavyJobExecutor,
                          Semaphore activeHeavyJobSlots, AppProperties appProperties, MetricsService metricsService,
                          SlowReasonAnalyzer slowReasonAnalyzer) {
        this.datasetLoader = datasetLoader;
        this.chunkedExecutor = chunkedExecutor;
        this.csvOutputWriter = csvOutputWriter;
        this.jobQueue = jobQueue;
        this.heavyJobExecutor = heavyJobExecutor;
        this.activeHeavyJobSlots = activeHeavyJobSlots;
        this.appProperties = appProperties;
        this.metricsService = metricsService;
        this.slowReasonAnalyzer = slowReasonAnalyzer;
    }

    @PostConstruct
    public void startDispatcher() {
        // 调度线程只做控流和投递，一般 1 个就足够。
        int workers = 1;
        for (int i = 0; i < workers; i++) {
            // 调度线程只负责从队列中取任务并串接后续执行，不承担 chunk 计算。
            Thread worker = new Thread(this::dispatchLoop, "job-dispatcher-" + (i + 1));
            worker.setDaemon(true);
            worker.start();
            workerThreads.add(worker);
        }
    }

    @PreDestroy
    public void stopDispatcher() {
        running.set(false);
        for (Thread worker : workerThreads) {
            worker.interrupt();
        }
    }

    public void submit(EncryptRequest request) {
        if (jobs.containsKey(request.getRequestId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate requestId");
        }

        DatasetSnapshot snapshot = datasetLoader.getSnapshot();
        if (snapshot.getRowCount() == 0) {
            // 未加载数据集时直接拒绝处理，避免生成空结果文件误导调试。
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Dataset is not loaded");
        }

        JobMetrics metrics = JobMetrics.queued(request.getRequestId());
        if (jobs.putIfAbsent(request.getRequestId(), metrics) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate requestId");
        }

        Runnable job = () -> process(request, metrics);
        boolean accepted = jobQueue.offer(job);
        if (!accepted) {
            jobs.remove(request.getRequestId());
            // 队列满时快速失败，避免请求继续堆积。
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Job queue is full");
        }
        metricsService.updateQueueSize(jobQueue.size());
    }

    public JobStatusView getStatus(String requestId) {
        JobMetrics metrics = jobs.get(requestId);
        if (metrics == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found");
        }
        return metrics.toView();
    }

    public Map<String, Object> queueInfo() {
        return Map.of(
                "queueSize", jobQueue.size(),
                "activeJobs", jobs.values().stream().filter(JobMetrics::isRunning).count(),
                "datasetRows", datasetLoader.getSnapshot().getRowCount()
        );
    }

    private void dispatchLoop() {
        while (running.get()) {
            try {
                Runnable job = jobQueue.take();
                metricsService.updateQueueSize(jobQueue.size());
                // 只有拿到重任务配额后，才允许请求进入完整数据处理阶段。
                activeHeavyJobSlots.acquire();
                heavyJobExecutor.execute(() -> {
                    try {
                        // 真正消耗 CPU 的是这里的完整请求处理流程。
                        job.run();
                    } finally {
                        activeHeavyJobSlots.release();
                        metricsService.updateQueueSize(jobQueue.size());
                    }
                });
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception exception) {
                log.error("Dispatcher failed", exception);
            }
        }
    }

    private void process(EncryptRequest request, JobMetrics metrics) {
        metrics.markRunning();
        metricsService.jobStarted();

        long computeStart = System.nanoTime();
        try {
            List<DatasetField> fields = request.getFieldsToEncrypt().stream()
                    .map(DatasetField::fromName)
                    .collect(Collectors.toList());

            // 先完成全部 chunk 计算，再统一写盘，便于拆分 compute 和 write 两段耗时。
            List<byte[]> chunks = chunkedExecutor.process(datasetLoader.getSnapshot(), fields, request.getSm4Key());
            metrics.setComputeMs(elapsedMillis(computeStart));

            long writeStart = System.nanoTime();
            Path output = Path.of(appProperties.getOutput().getDirectory(), request.getRequestId() + ".csv");
            csvOutputWriter.write(output, chunks);
            metrics.setWriteMs(elapsedMillis(writeStart));
            metrics.markSucceeded(output.toAbsolutePath().toString());

            String slowReason = slowReasonAnalyzer.analyze(metrics, jobQueue.size());
            // 结构化日志方便后续做慢请求归因。
            log.info("requestId={} state={} queueWaitMs={} computeMs={} writeMs={} totalMs={} slowReason={}",
                    request.getRequestId(),
                    metrics.getState(),
                    metrics.getQueueWaitMs(),
                    metrics.getComputeMs(),
                    metrics.getWriteMs(),
                    metrics.getTotalMs(),
                    slowReason
            );
            metricsService.jobSucceeded(metrics);
        } catch (IllegalArgumentException | java.util.concurrent.ExecutionException | InterruptedException | java.io.IOException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            metrics.markFailed(ex.getMessage());
            metricsService.jobFailed(metrics);
            log.error("requestId={} failed", request.getRequestId(), ex);
        } finally {
            metricsService.jobFinished(jobQueue.size());
        }
    }

    private long elapsedMillis(long startNano) {
        return Math.max(0L, (System.nanoTime() - startNano) / 1_000_000L);
    }
}

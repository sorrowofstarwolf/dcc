package com.cmb.dcc.service;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.EncryptRequest;
import com.cmb.dcc.model.JobStatusView;
import com.cmb.dcc.monitor.JobMetrics;
import com.cmb.dcc.monitor.MetricsService;
import com.cmb.dcc.monitor.SlowReasonAnalyzer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
public class EncryptService {
    private static final Logger log = LoggerFactory.getLogger(EncryptService.class);

    private final DatasetLoader datasetLoader;
    private final ChunkedExecutor chunkedExecutor;
    private final CsvOutputWriter csvOutputWriter;
    private final BlockingQueue<Runnable> jobQueue;
    private final ThreadPoolExecutor chunkExecutor;
    private final ThreadPoolExecutor heavyJobExecutor;
    private final ThreadPoolExecutor writeExecutor;
    private final Semaphore activeHeavyJobSlots;
    private final AppProperties appProperties;
    private final MetricsService metricsService;
    private final SlowReasonAnalyzer slowReasonAnalyzer;
    private final ConcurrentHashMap<String, JobMetrics> jobs = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final List<Thread> workerThreads = new ArrayList<>();

    public EncryptService(DatasetLoader datasetLoader, ChunkedExecutor chunkedExecutor, CsvOutputWriter csvOutputWriter,
                          BlockingQueue<Runnable> jobQueue, ThreadPoolExecutor chunkExecutor,
                          ThreadPoolExecutor heavyJobExecutor,
                          ThreadPoolExecutor writeExecutor, Semaphore activeHeavyJobSlots,
                          AppProperties appProperties, MetricsService metricsService,
                          SlowReasonAnalyzer slowReasonAnalyzer) {
        this.datasetLoader = datasetLoader;
        this.chunkedExecutor = chunkedExecutor;
        this.csvOutputWriter = csvOutputWriter;
        this.jobQueue = jobQueue;
        this.chunkExecutor = chunkExecutor;
        this.heavyJobExecutor = heavyJobExecutor;
        this.writeExecutor = writeExecutor;
        this.activeHeavyJobSlots = activeHeavyJobSlots;
        this.appProperties = appProperties;
        this.metricsService = metricsService;
        this.slowReasonAnalyzer = slowReasonAnalyzer;
    }

    @PostConstruct
    public void startDispatcher() {
        int workers = 1;
        for (int i = 0; i < workers; i++) {
            Thread worker = new Thread(this::dispatchLoop, "job-dispatcher-" + (i + 1));
            worker.setDaemon(true);
            worker.start();
            workerThreads.add(worker);
        }
        metricsService.bindExecutorMetrics("dcc_chunk_executor", chunkExecutor);
        metricsService.bindExecutorMetrics("dcc_heavy_job_executor", heavyJobExecutor);
        metricsService.bindExecutorMetrics("dcc_write_executor", writeExecutor);
        metricsService.bindSemaphoreMetrics("dcc_active_heavy_job_slots", activeHeavyJobSlots);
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
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("queueSize", jobQueue.size());
        info.put("activeJobs", jobs.values().stream().filter(JobMetrics::isRunning).count());
        info.put("datasetRows", datasetLoader.getSnapshot().getRowCount());
        info.put("datasetPath", appProperties.getDataset().getPath());
        info.put("outputDirectory", appProperties.getOutput().getDirectory());
        info.put("configuredWorkers", appProperties.getExecutor().getWorkers());
        info.put("configuredActiveHeavyJobs", appProperties.getExecutor().getActiveHeavyJobs());
        info.put("configuredWriteWorkers", appProperties.getExecutor().getWriteWorkers());
        info.put("configuredQueueCapacity", appProperties.getExecutor().getQueueCapacity());
        info.put("configuredChunkSize", appProperties.getExecutor().getChunkSize());
        info.put("configuredWriteQueueCapacity", appProperties.getExecutor().getWriteQueueCapacity());
        info.put("heavyJobSlotsAvailable", activeHeavyJobSlots.availablePermits());
        info.put("heavyJobSlotWaiters", activeHeavyJobSlots.getQueueLength());
        info.put("heavyJobExecutorActive", heavyJobExecutor.getActiveCount());
        info.put("heavyJobExecutorPoolSize", heavyJobExecutor.getPoolSize());
        info.put("heavyJobExecutorQueueSize", heavyJobExecutor.getQueue().size());
        info.put("chunkExecutorActive", chunkExecutor.getActiveCount());
        info.put("chunkExecutorPoolSize", chunkExecutor.getPoolSize());
        info.put("chunkExecutorQueueSize", chunkExecutor.getQueue().size());
        info.put("writeExecutorActive", writeExecutor.getActiveCount());
        info.put("writeExecutorPoolSize", writeExecutor.getPoolSize());
        info.put("writeExecutorQueueSize", writeExecutor.getQueue().size());
        return info;
    }

    private void dispatchLoop() {
        while (running.get()) {
            try {
                Runnable job = jobQueue.take();
                metricsService.updateQueueSize(jobQueue.size());
                activeHeavyJobSlots.acquire();
                heavyJobExecutor.execute(() -> {
                    try {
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

        RequestWriteChannel writeChannel = null;
        try {
            long fieldResolveStart = System.nanoTime();
            List<DatasetField> fields = request.getFieldsToEncrypt().stream()
                    .map(DatasetField::fromName)
                    .collect(Collectors.toList());
            metrics.setFieldResolveMs(elapsedMillis(fieldResolveStart));

            Path output = Path.of(appProperties.getOutput().getDirectory(), request.getRequestId() + ".csv");
            writeChannel = createWriteChannel(request.getRequestId(), output, metrics);
            RequestWriteChannel activeChannel = writeChannel;

            long computeStart = System.nanoTime();
            ChunkExecutionResult chunkResult = chunkedExecutor.process(
                    datasetLoader.getSnapshot(),
                    fields,
                    request.getSm4Key(),
                    chunkBytes -> {
                        try {
                            activeChannel.write(chunkBytes);
                        } catch (InterruptedException interruptedException) {
                            Thread.currentThread().interrupt();
                            throw new IOException("write channel interrupted", interruptedException);
                        }
                    }
            );
            metrics.setChunkCount(chunkResult.getChunkCount());
            metrics.setChunkWaitMs(chunkResult.getChunkWaitMs());
            metrics.setChunkRenderMs(chunkResult.getChunkRenderMs());
            metrics.setChunkWallMs(chunkResult.getChunkWallMs());
            metrics.setComputeMs(elapsedMillis(computeStart));
            writeChannel.complete();
        } catch (IllegalArgumentException | ExecutionException | InterruptedException | IOException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (writeChannel != null) {
                writeChannel.fail(ex);
            } else {
                metrics.markFailed(ex.getMessage());
                metricsService.jobFailed(metrics);
                metricsService.jobFinished(jobQueue.size());
                log.error("requestId={} failed before writer started", request.getRequestId(), ex);
            }
        }
    }

    private RequestWriteChannel createWriteChannel(String requestId, Path output, JobMetrics metrics) {
        int queueCapacity = Math.max(1, appProperties.getExecutor().getWriteQueueCapacity());
        RequestWriteChannel channel = new RequestWriteChannel(queueCapacity);
        writeExecutor.execute(() -> drainWriteQueue(requestId, output, metrics, channel));
        return channel;
    }

    private void drainWriteQueue(String requestId, Path output, JobMetrics metrics, RequestWriteChannel channel) {
        long totalWriteMs = 0L;
        try (CsvOutputWriter.ChunkOutput chunkOutput = csvOutputWriter.open(output)) {
            while (true) {
                WriteEvent event = channel.take();
                if (event.kind == WriteEventKind.END) {
                    break;
                }
                if (event.kind == WriteEventKind.FAIL) {
                    throw asIOException(event.failure);
                }

                long writeStart = System.nanoTime();
                chunkOutput.write(event.chunkBytes);
                totalWriteMs += elapsedMillis(writeStart);
            }

            metrics.setWriteMs(totalWriteMs);
            metrics.markSucceeded(output.toAbsolutePath().toString());
            String slowReason = slowReasonAnalyzer.analyze(metrics, jobQueue.size());
            log.info(
                    "requestId={} state={} queueWaitMs={} computeMs={} fieldResolveMs={} chunkWaitMs={} chunkRenderMs={} chunkWallMs={} chunkCount={} writeMs={} totalMs={} slowReason={}",
                    requestId,
                    metrics.getState(),
                    metrics.getQueueWaitMs(),
                    metrics.getComputeMs(),
                    metrics.getFieldResolveMs(),
                    metrics.getChunkWaitMs(),
                    metrics.getChunkRenderMs(),
                    metrics.getChunkWallMs(),
                    metrics.getChunkCount(),
                    metrics.getWriteMs(),
                    metrics.getTotalMs(),
                    slowReason
            );
            metricsService.jobSucceeded(metrics);
        } catch (Exception ex) {
            channel.markWriterFailed(ex);
            metrics.markFailed(ex.getMessage());
            metricsService.jobFailed(metrics);
            deleteQuietly(output);
            log.error("requestId={} failed", requestId, ex);
        } finally {
            metricsService.jobFinished(jobQueue.size());
        }
    }

    private IOException asIOException(Throwable failure) {
        if (failure instanceof IOException) {
            return (IOException) failure;
        }
        return new IOException(failure == null ? "writer or compute failed" : failure.getMessage(), failure);
    }

    private void deleteQuietly(Path output) {
        try {
            Files.deleteIfExists(output);
        } catch (IOException ignored) {
            // 删除失败不影响主流程，只保留原始异常。
        }
    }

    private long elapsedMillis(long startNano) {
        return Math.max(0L, (System.nanoTime() - startNano) / 1_000_000L);
    }

    private static final class RequestWriteChannel {
        private final ArrayBlockingQueue<WriteEvent> queue;
        private final AtomicReference<Throwable> writerFailure = new AtomicReference<>();

        private RequestWriteChannel(int capacity) {
            this.queue = new ArrayBlockingQueue<>(capacity);
        }

        private void write(byte[] chunkBytes) throws IOException, InterruptedException {
            offerUntilAccepted(WriteEvent.data(chunkBytes));
        }

        private void complete() throws InterruptedException, IOException {
            offerUntilAccepted(WriteEvent.end());
        }

        private void fail(Throwable failure) {
            try {
                offerUntilAccepted(WriteEvent.fail(failure));
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // 写线程已经失败时，不再覆盖原始异常。
            }
        }

        private WriteEvent take() throws InterruptedException {
            return queue.take();
        }

        private void markWriterFailed(Throwable failure) {
            writerFailure.compareAndSet(null, failure);
        }

        private void offerUntilAccepted(WriteEvent event) throws InterruptedException, IOException {
            while (true) {
                Throwable failure = writerFailure.get();
                if (failure != null) {
                    throw toIOException(failure);
                }
                if (queue.offer(event, 100, TimeUnit.MILLISECONDS)) {
                    return;
                }
            }
        }

        private IOException toIOException(Throwable failure) {
            if (failure instanceof IOException) {
                return (IOException) failure;
            }
            return new IOException(failure == null ? "writer or compute failed" : failure.getMessage(), failure);
        }
    }

    private enum WriteEventKind {
        DATA,
        END,
        FAIL
    }

    private static final class WriteEvent {
        private final WriteEventKind kind;
        private final byte[] chunkBytes;
        private final Throwable failure;

        private WriteEvent(WriteEventKind kind, byte[] chunkBytes, Throwable failure) {
            this.kind = kind;
            this.chunkBytes = chunkBytes;
            this.failure = failure;
        }

        private static WriteEvent data(byte[] chunkBytes) {
            return new WriteEvent(WriteEventKind.DATA, chunkBytes, null);
        }

        private static WriteEvent end() {
            return new WriteEvent(WriteEventKind.END, null, null);
        }

        private static WriteEvent fail(Throwable failure) {
            return new WriteEvent(WriteEventKind.FAIL, null, failure);
        }
    }
}

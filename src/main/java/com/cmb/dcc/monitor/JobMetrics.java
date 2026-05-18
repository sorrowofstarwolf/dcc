package com.cmb.dcc.monitor;

import com.cmb.dcc.model.JobState;
import com.cmb.dcc.model.JobStatusView;

public class JobMetrics {
    private final String requestId;
    private final long createdAtMillis;
    private volatile JobState state;
    private volatile long queueWaitMs;
    private volatile long computeMs;
    private volatile long fieldResolveMs;
    private volatile long chunkWaitMs;
    private volatile long chunkRenderMs;
    private volatile long chunkWallMs;
    private volatile int chunkCount;
    private volatile long writeMs;
    private volatile long totalMs;
    private volatile String outputFile = "";
    private volatile String message = "";

    private JobMetrics(String requestId, JobState state) {
        this.requestId = requestId;
        this.state = state;
        this.createdAtMillis = System.currentTimeMillis();
    }

    public static JobMetrics queued(String requestId) {
        return new JobMetrics(requestId, JobState.QUEUED);
    }

    public void markRunning() {
        this.state = JobState.RUNNING;
        this.queueWaitMs = Math.max(0L, System.currentTimeMillis() - createdAtMillis);
    }

    public void markSucceeded(String outputFile) {
        this.state = JobState.SUCCEEDED;
        this.outputFile = outputFile;
        this.totalMs = queueWaitMs + computeMs + writeMs;
    }

    public void markFailed(String message) {
        this.state = JobState.FAILED;
        this.message = message == null ? "" : message;
        this.totalMs = Math.max(0L, System.currentTimeMillis() - createdAtMillis);
    }

    public JobStatusView toView() {
        return new JobStatusView(
                requestId,
                state,
                outputFile,
                queueWaitMs,
                computeMs,
                fieldResolveMs,
                chunkWaitMs,
                chunkRenderMs,
                chunkWallMs,
                chunkCount,
                writeMs,
                totalMs,
                message
        );
    }

    public String getRequestId() {
        return requestId;
    }

    public JobState getState() {
        return state;
    }

    public boolean isRunning() {
        return state == JobState.RUNNING;
    }

    public long getQueueWaitMs() {
        return queueWaitMs;
    }

    public long getComputeMs() {
        return computeMs;
    }

    public void setComputeMs(long computeMs) {
        this.computeMs = computeMs;
    }

    public long getFieldResolveMs() {
        return fieldResolveMs;
    }

    public void setFieldResolveMs(long fieldResolveMs) {
        this.fieldResolveMs = fieldResolveMs;
    }

    public long getChunkWaitMs() {
        return chunkWaitMs;
    }

    public void setChunkWaitMs(long chunkWaitMs) {
        this.chunkWaitMs = chunkWaitMs;
    }

    public long getChunkRenderMs() {
        return chunkRenderMs;
    }

    public void setChunkRenderMs(long chunkRenderMs) {
        this.chunkRenderMs = chunkRenderMs;
    }

    public long getChunkWallMs() {
        return chunkWallMs;
    }

    public void setChunkWallMs(long chunkWallMs) {
        this.chunkWallMs = chunkWallMs;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(int chunkCount) {
        this.chunkCount = chunkCount;
    }

    public long getWriteMs() {
        return writeMs;
    }

    public void setWriteMs(long writeMs) {
        this.writeMs = writeMs;
    }

    public long getTotalMs() {
        return totalMs;
    }
}

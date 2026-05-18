package com.cmb.dcc.model;

public class JobStatusView {
    private final String requestId;
    private final JobState state;
    private final String outputFile;
    private final long queueWaitMs;
    private final long computeMs;
    private final long fieldResolveMs;
    private final long chunkWaitMs;
    private final long chunkRenderMs;
    private final long chunkWallMs;
    private final int chunkCount;
    private final long writeMs;
    private final long totalMs;
    private final String message;

    public JobStatusView(String requestId, JobState state, String outputFile, long queueWaitMs, long computeMs,
                         long fieldResolveMs, long chunkWaitMs, long chunkRenderMs, long chunkWallMs, int chunkCount,
                         long writeMs, long totalMs, String message) {
        this.requestId = requestId;
        this.state = state;
        this.outputFile = outputFile;
        this.queueWaitMs = queueWaitMs;
        this.computeMs = computeMs;
        this.fieldResolveMs = fieldResolveMs;
        this.chunkWaitMs = chunkWaitMs;
        this.chunkRenderMs = chunkRenderMs;
        this.chunkWallMs = chunkWallMs;
        this.chunkCount = chunkCount;
        this.writeMs = writeMs;
        this.totalMs = totalMs;
        this.message = message;
    }

    public String getRequestId() {
        return requestId;
    }

    public JobState getState() {
        return state;
    }

    public String getOutputFile() {
        return outputFile;
    }

    public long getQueueWaitMs() {
        return queueWaitMs;
    }

    public long getComputeMs() {
        return computeMs;
    }

    public long getFieldResolveMs() {
        return fieldResolveMs;
    }

    public long getChunkWaitMs() {
        return chunkWaitMs;
    }

    public long getChunkRenderMs() {
        return chunkRenderMs;
    }

    public long getChunkWallMs() {
        return chunkWallMs;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    public long getWriteMs() {
        return writeMs;
    }

    public long getTotalMs() {
        return totalMs;
    }

    public String getMessage() {
        return message;
    }
}

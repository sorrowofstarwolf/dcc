package com.cmb.dcc.model;

public class JobStatusView {
    private final String requestId;
    private final JobState state;
    private final String outputFile;
    private final long queueWaitMs;
    private final long computeMs;
    private final long writeMs;
    private final long totalMs;
    private final String message;

    public JobStatusView(String requestId, JobState state, String outputFile, long queueWaitMs, long computeMs,
                         long writeMs, long totalMs, String message) {
        this.requestId = requestId;
        this.state = state;
        this.outputFile = outputFile;
        this.queueWaitMs = queueWaitMs;
        this.computeMs = computeMs;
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

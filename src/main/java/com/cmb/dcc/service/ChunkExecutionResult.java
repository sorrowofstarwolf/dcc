package com.cmb.dcc.service;

public class ChunkExecutionResult {
    private final int chunkCount;
    private final long chunkWaitMs;
    private final long chunkRenderMs;
    private final long chunkWallMs;
    private final long chunkWriteMs;

    public ChunkExecutionResult(int chunkCount, long chunkWaitMs, long chunkRenderMs,
                                long chunkWallMs, long chunkWriteMs) {
        this.chunkCount = chunkCount;
        this.chunkWaitMs = chunkWaitMs;
        this.chunkRenderMs = chunkRenderMs;
        this.chunkWallMs = chunkWallMs;
        this.chunkWriteMs = chunkWriteMs;
    }

    public int getChunkCount() {
        return chunkCount;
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

    public long getChunkWriteMs() {
        return chunkWriteMs;
    }
}

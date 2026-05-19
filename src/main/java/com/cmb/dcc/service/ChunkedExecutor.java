package com.cmb.dcc.service;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.FieldKind;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

@Component
public class ChunkedExecutor {
    private static final byte COMMA = (byte) ',';
    private static final byte NEWLINE = (byte) '\n';

    private final ThreadPoolExecutor chunkExecutor;
    private final AppProperties appProperties;
    private final Sm4Processor sm4Processor;

    public ChunkedExecutor(ThreadPoolExecutor chunkExecutor, AppProperties appProperties,
                           Sm4Processor sm4Processor) {
        this.chunkExecutor = chunkExecutor;
        this.appProperties = appProperties;
        this.sm4Processor = sm4Processor;
    }

    public ChunkExecutionResult process(DatasetSnapshot snapshot, List<DatasetField> fields, String sm4Key,
                                        ChunkWriter chunkWriter)
            throws ExecutionException, InterruptedException, IOException {
        int rowCount = snapshot.getRowCount();
        int chunkSize = appProperties.getExecutor().getChunkSize();
        int totalChunks = Math.max(1, (rowCount + chunkSize - 1) / chunkSize);
        ExecutorCompletionService<ChunkTaskResult> completionService =
                new ExecutorCompletionService<>(chunkExecutor);
        long chunkWallStart = System.nanoTime();

        List<byte[]> orderedChunks = new ArrayList<>(totalChunks);
        for (int i = 0; i < totalChunks; i++) {
            orderedChunks.add(null);
        }

        int chunkIndex = 0;
        for (int start = 0; start < rowCount; start += chunkSize) {
            int currentChunkIndex = chunkIndex++;
            int chunkStart = start;
            int chunkEnd = Math.min(rowCount, start + chunkSize);
            long submittedAtNanos = System.nanoTime();
            Callable<ChunkTaskResult> task = () -> renderChunk(
                    snapshot,
                    fields,
                    sm4Key,
                    currentChunkIndex,
                    chunkStart,
                    chunkEnd,
                    submittedAtNanos
            );
            completionService.submit(task);
        }

        long chunkWaitMs = 0L;
        long chunkRenderMs = 0L;
        long chunkWriteMs = 0L;
        int nextChunkToWrite = 0;
        for (int i = 0; i < totalChunks; i++) {
            Future<ChunkTaskResult> completed = completionService.take();
            ChunkTaskResult result = completed.get();
            chunkWaitMs += result.waitMs();
            chunkRenderMs += result.renderMs();
            orderedChunks.set(result.chunkIndex(), result.chunkBytes());

            while (nextChunkToWrite < totalChunks) {
                byte[] chunkBytes = orderedChunks.get(nextChunkToWrite);
                if (chunkBytes == null) {
                    break;
                }
                orderedChunks.set(nextChunkToWrite, null);
                long writeStart = System.nanoTime();
                chunkWriter.write(chunkBytes);
                chunkWriteMs += Math.max(0L, (System.nanoTime() - writeStart) / 1_000_000L);
                nextChunkToWrite++;
            }
        }

        long chunkWallMs = Math.max(0L, (System.nanoTime() - chunkWallStart) / 1_000_000L);
        return new ChunkExecutionResult(totalChunks, chunkWaitMs, chunkRenderMs, chunkWallMs, chunkWriteMs);
    }

    private ChunkTaskResult renderChunk(DatasetSnapshot snapshot, List<DatasetField> fields, String sm4Key,
                                        int chunkIndex, int startInclusive, int endExclusive,
                                        long submittedAtNanos) {
        long startedAtNanos = System.nanoTime();
        byte[] chunkBytes = renderChunk(snapshot, fields, sm4Key, startInclusive, endExclusive);
        long finishedAtNanos = System.nanoTime();
        long waitMs = Math.max(0L, (startedAtNanos - submittedAtNanos) / 1_000_000L);
        long renderMs = Math.max(0L, (finishedAtNanos - startedAtNanos) / 1_000_000L);
        return new ChunkTaskResult(chunkIndex, chunkBytes, waitMs, renderMs);
    }

    private byte[] renderChunk(DatasetSnapshot snapshot, List<DatasetField> fields, String sm4Key,
                               int startInclusive, int endExclusive) {
        int rowCount = endExclusive - startInclusive;
        ChunkBytesBuffer buffer = new ChunkBytesBuffer(estimateByteCapacity(fields, rowCount));
        Sm4Processor.Sm4Session session = sm4Processor.openSession(sm4Key);

        for (int rowIndex = startInclusive; rowIndex < endExclusive; rowIndex++) {
            for (int fieldIndex = 0; fieldIndex < fields.size(); fieldIndex++) {
                DatasetField field = fields.get(fieldIndex);
                if (field.getKind() == FieldKind.MASK) {
                    // 掩码列直接复用预计算结果，避免重复构造中间字符串。
                    buffer.append(snapshot.maskedBytesAt(field, rowIndex));
                } else {
                    // SM4 列保持逐行直写，避免先整列 materialize 再按行二次拷贝。
                    session.appendEncryptedHex(snapshot.sm4RawBytesAt(field, rowIndex), buffer);
                }
                if (fieldIndex < fields.size() - 1) {
                    buffer.append(COMMA);
                }
            }
            buffer.append(NEWLINE);
        }

        return buffer.toByteArray();
    }

    int estimateByteCapacity(List<DatasetField> fields, int rowCount) {
        int rowWidth = 0;
        for (DatasetField field : fields) {
            rowWidth += field.getKind() == FieldKind.MASK ? 8 : 48;
        }
        rowWidth += Math.max(1, fields.size());
        return Math.max(512, rowCount * rowWidth);
    }

    private static final class ChunkTaskResult {
        private final int chunkIndex;
        private final byte[] chunkBytes;
        private final long waitMs;
        private final long renderMs;

        private ChunkTaskResult(int chunkIndex, byte[] chunkBytes, long waitMs, long renderMs) {
            this.chunkIndex = chunkIndex;
            this.chunkBytes = chunkBytes;
            this.waitMs = waitMs;
            this.renderMs = renderMs;
        }

        private int chunkIndex() {
            return chunkIndex;
        }

        private byte[] chunkBytes() {
            return chunkBytes;
        }

        private long waitMs() {
            return waitMs;
        }

        private long renderMs() {
            return renderMs;
        }
    }

    @FunctionalInterface
    public interface ChunkWriter {
        void write(byte[] chunkBytes) throws IOException;
    }
}

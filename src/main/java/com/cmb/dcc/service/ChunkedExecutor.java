package com.cmb.dcc.service;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.FieldKind;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

@Component
public class ChunkedExecutor {
    private static final ThreadLocal<ChunkRenderContext> CHUNK_CONTEXT =
            ThreadLocal.withInitial(ChunkRenderContext::new);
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

    public List<byte[]> process(DatasetSnapshot snapshot, List<DatasetField> fields, String sm4Key)
            throws ExecutionException, InterruptedException {
        int rowCount = snapshot.getRowCount();
        int chunkSize = appProperties.getExecutor().getChunkSize();
        List<Future<byte[]>> futures = new ArrayList<>();

        for (int start = 0; start < rowCount; start += chunkSize) {
            int chunkStart = start;
            int chunkEnd = Math.min(rowCount, start + chunkSize);
            // 一个请求拆成多个 chunk 并行执行，但最终按提交顺序收集结果，保证输出行顺序不变。
            futures.add(chunkExecutor.submit(() -> renderChunk(snapshot, fields, sm4Key, chunkStart, chunkEnd)));
        }

        List<byte[]> rendered = new ArrayList<>(futures.size());
        for (Future<byte[]> future : futures) {
            rendered.add(future.get());
        }
        return rendered;
    }

    private byte[] renderChunk(DatasetSnapshot snapshot, List<DatasetField> fields, String sm4Key,
                               int startInclusive, int endExclusive) {
        // 这一版仍然按 byte 渲染 chunk，但进一步去掉 SM4 十六进制的中间 byte[]。
        ChunkRenderContext context = CHUNK_CONTEXT.get();
        ChunkBytesBuffer buffer = context.prepareBuffer(estimateByteCapacity(fields, endExclusive - startInclusive));
        Sm4Processor.Sm4Session session = sm4Processor.openSession(sm4Key);

        for (int rowIndex = startInclusive; rowIndex < endExclusive; rowIndex++) {
            for (int fieldIndex = 0; fieldIndex < fields.size(); fieldIndex++) {
                DatasetField field = fields.get(fieldIndex);
                if (field.getKind() == FieldKind.MASK) {
                    buffer.append(snapshot.maskedBytesAt(field, rowIndex));
                } else {
                    session.appendEncryptedHex(snapshot.sm4RawBytesAt(field, rowIndex), buffer);
                }
                if (fieldIndex < fields.size() - 1) {
                    buffer.append(COMMA);
                }
            }
            // 输出文件要求与输入行顺序完全一致，因此每行都按 CSV 规则追加换行。
            buffer.append(NEWLINE);
        }

        return buffer.toByteArray();
    }

    private int estimateByteCapacity(List<DatasetField> fields, int rowCount) {
        int rowWidth = 0;
        for (DatasetField field : fields) {
            // SM4 十六进制输出明显更长，这里按更保守的经验值预估缓冲大小。
            rowWidth += field.getKind() == FieldKind.MASK ? 8 : 48;
        }
        rowWidth += Math.max(1, fields.size());
        return Math.max(512, rowCount * rowWidth);
    }

    /**
     * 线程内复用 chunk 渲染缓冲，避免每个 chunk 都重新分配一块大的 byte 数组。
     */
    private static final class ChunkRenderContext {
        private final ChunkBytesBuffer buffer;

        private ChunkRenderContext() {
            this.buffer = new ChunkBytesBuffer();
        }

        private ChunkBytesBuffer prepareBuffer(int expectedBytes) {
            buffer.reset(expectedBytes);
            return buffer;
        }
    }
}

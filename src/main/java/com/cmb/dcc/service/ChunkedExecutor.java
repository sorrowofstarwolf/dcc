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
    private final ThreadPoolExecutor chunkExecutor;
    private final AppProperties appProperties;
    private final MaskProcessor maskProcessor;
    private final Sm4Processor sm4Processor;

    public ChunkedExecutor(ThreadPoolExecutor chunkExecutor, AppProperties appProperties,
                           MaskProcessor maskProcessor, Sm4Processor sm4Processor) {
        this.chunkExecutor = chunkExecutor;
        this.appProperties = appProperties;
        this.maskProcessor = maskProcessor;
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
            // 一个请求拆成多个 chunk 并行执行，但最终按提交顺序收集结果，保证输出行序一致。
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
        // 每个 chunk 单独构建结果缓冲，避免整份结果长时间驻留在堆里。
        StringBuilder builder = new StringBuilder((endExclusive - startInclusive) * Math.max(32, fields.size() * 24));
        Sm4Processor.Sm4Session session = sm4Processor.openSession(sm4Key);

        for (int rowIndex = startInclusive; rowIndex < endExclusive; rowIndex++) {
            for (int fieldIndex = 0; fieldIndex < fields.size(); fieldIndex++) {
                DatasetField field = fields.get(fieldIndex);
                String value = field.getKind() == FieldKind.MASK
                        ? maskProcessor.process(snapshot, field, rowIndex)
                        : session.encryptToHex(snapshot.valueAt(field, rowIndex));
                builder.append(value);
                if (fieldIndex < fields.size() - 1) {
                    builder.append(',');
                }
            }
            // 输出文件要求与输入行顺序完全一致，因此每行都按 CSV 规则拼接换行。
            builder.append('\n');
        }

        return builder.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}

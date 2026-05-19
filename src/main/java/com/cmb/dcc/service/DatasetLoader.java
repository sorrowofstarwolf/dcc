package com.cmb.dcc.service;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.FieldKind;
import com.cmb.dcc.util.MaskUtils;
import com.univocity.parsers.csv.CsvParser;
import com.univocity.parsers.csv.CsvParserSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class DatasetLoader {
    private static final Logger log = LoggerFactory.getLogger(DatasetLoader.class);

    private final AppProperties appProperties;
    private volatile DatasetSnapshot snapshot;

    public DatasetLoader(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @PostConstruct
    public void loadOnStartup() throws IOException {
        String path = appProperties.getDataset().getPath();
        if (!StringUtils.hasText(path)) {
            // 未配置数据集时允许服务启动，便于先做接口联调。
            log.warn("No dataset configured. Set dcc.dataset.path to preload data.");
            snapshot = emptySnapshot();
            return;
        }

        Path datasetPath = Path.of(path);
        if (!Files.exists(datasetPath)) {
            if (appProperties.getDataset().isRequired()) {
                throw new IOException("Dataset file does not exist: " + datasetPath);
            }
            log.warn("Dataset file {} does not exist. Starting with empty dataset.", datasetPath);
            snapshot = emptySnapshot();
            return;
        }

        snapshot = load(datasetPath);
        log.info("Loaded dataset rows={}", snapshot.getRowCount());
    }

    public DatasetSnapshot getSnapshot() {
        return snapshot;
    }

    private DatasetSnapshot load(Path datasetPath) throws IOException {
        CsvParserSettings settings = new CsvParserSettings();
        settings.setHeaderExtractionEnabled(true);
        settings.setLineSeparatorDetectionEnabled(true);
        settings.setReadInputOnSeparateThread(false);
        settings.setNullValue("");
        settings.trimValues(false);

        EnumMap<DatasetField, List<String>> raw = new EnumMap<>(DatasetField.class);
        for (DatasetField field : DatasetField.values()) {
            raw.put(field, new ArrayList<>());
        }

        try (Reader reader = Files.newBufferedReader(datasetPath, StandardCharsets.UTF_8)) {
            CsvParser parser = new CsvParser(settings);
            parser.beginParsing(reader);

            String[] row;
            Map<String, Integer> headers = parser.getContext().headers() == null
                    ? Map.of()
                    : indexHeaders(parser.getContext().headers());
            while ((row = parser.parseNext()) != null) {
                // 每次解析一行后，按字段列写入对应的列缓存，后续请求直接走内存。
                for (DatasetField field : DatasetField.values()) {
                    Integer index = headers.get(field.getFieldName());
                    if (index == null || index >= row.length) {
                        throw new IllegalStateException("Missing required field in CSV: " + field.getFieldName());
                    }
                    raw.get(field).add(row[index]);
                }
            }
            parser.stopParsing();
        }

        int rowCount = raw.get(DatasetField.USER_ID).size();
        EnumMap<DatasetField, String[]> rawColumns = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, String[]> maskedColumns = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, byte[][]> maskedBytes = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, byte[][]> sm4RawBytes = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, Sm4PreparedColumn> sm4PreparedInputs = new EnumMap<>(DatasetField.class);

        for (DatasetField field : DatasetField.values()) {
            String[] values = raw.get(field).toArray(new String[0]);
            rawColumns.put(field, values);

            if (field.getKind() == FieldKind.MASK) {
                // 掩码字段启动时同时缓存字符串结果和最终 UTF-8 输出字节，避免请求阶段重复编码。
                String[] masked = new String[rowCount];
                byte[][] maskedUtf8 = new byte[rowCount][];
                for (int i = 0; i < rowCount; i++) {
                    masked[i] = MaskUtils.mask(values[i]);
                    maskedUtf8[i] = masked[i].getBytes(StandardCharsets.UTF_8);
                }
                maskedColumns.put(field, masked);
                maskedBytes.put(field, maskedUtf8);
                continue;
            }

            // SM4 字段保留原始 UTF-8 字节，后续加密链路直接使用这些字节输入。
            byte[][] rawBytes = new byte[rowCount][];
            byte[][] preparedInputs = new byte[rowCount][];
            for (int i = 0; i < rowCount; i++) {
                rawBytes[i] = values[i].getBytes(StandardCharsets.UTF_8);
                preparedInputs[i] = Sm4Processor.prepareCbcInput(rawBytes[i]);
            }
            sm4RawBytes.put(field, rawBytes);
            sm4PreparedInputs.put(field, new Sm4PreparedColumn(preparedInputs));
        }

        return new DatasetSnapshot(rowCount, rawColumns, maskedColumns, maskedBytes, sm4RawBytes, sm4PreparedInputs);
    }

    private Map<String, Integer> indexHeaders(String[] headers) {
        java.util.HashMap<String, Integer> indexMap = new java.util.HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            indexMap.put(headers[i], i);
        }
        return indexMap;
    }

    private DatasetSnapshot emptySnapshot() {
        EnumMap<DatasetField, String[]> rawColumns = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, String[]> maskedColumns = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, byte[][]> maskedBytes = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, byte[][]> sm4RawBytes = new EnumMap<>(DatasetField.class);
        EnumMap<DatasetField, Sm4PreparedColumn> sm4PreparedInputs = new EnumMap<>(DatasetField.class);
        for (DatasetField field : DatasetField.values()) {
            rawColumns.put(field, new String[0]);
            if (field.getKind() == FieldKind.MASK) {
                maskedColumns.put(field, new String[0]);
                maskedBytes.put(field, new byte[0][]);
            } else {
                sm4RawBytes.put(field, new byte[0][]);
                sm4PreparedInputs.put(field, new Sm4PreparedColumn(new byte[0][]));
            }
        }
        return new DatasetSnapshot(0, rawColumns, maskedColumns, maskedBytes, sm4RawBytes, sm4PreparedInputs);
    }
}

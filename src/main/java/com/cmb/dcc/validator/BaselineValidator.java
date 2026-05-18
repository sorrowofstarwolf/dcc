package com.cmb.dcc.validator;

import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.EncryptRequest;
import com.cmb.dcc.model.FieldKind;
import com.cmb.dcc.service.DatasetLoader;
import com.cmb.dcc.service.DatasetSnapshot;
import com.cmb.dcc.service.MaskProcessor;
import com.cmb.dcc.service.Sm4Processor;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 单线程 baseline 校验器。
 * 竞赛当前要求输出行顺序必须与输入一致，因此默认采用有序逐行比较。
 */
@Component
public class BaselineValidator {
    private final DatasetLoader datasetLoader;
    private final MaskProcessor maskProcessor;
    private final Sm4Processor sm4Processor;

    public BaselineValidator(DatasetLoader datasetLoader, MaskProcessor maskProcessor, Sm4Processor sm4Processor) {
        this.datasetLoader = datasetLoader;
        this.maskProcessor = maskProcessor;
        this.sm4Processor = sm4Processor;
    }

    public Path generateBaselineFile(EncryptRequest request, Path targetFile) throws IOException {
        DatasetSnapshot snapshot = datasetLoader.getSnapshot();
        List<DatasetField> fields = request.getFieldsToEncrypt().stream()
                .map(DatasetField::fromName)
                .collect(Collectors.toList());

        Files.createDirectories(targetFile.getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(targetFile, StandardCharsets.UTF_8)) {
            // baseline 版本故意使用最直接的单线程逐行处理逻辑，方便和正式输出逐行对齐比较。
            Sm4Processor.Sm4Session session = sm4Processor.openSession(request.getSm4Key());
            for (int rowIndex = 0; rowIndex < snapshot.getRowCount(); rowIndex++) {
                for (int fieldIndex = 0; fieldIndex < fields.size(); fieldIndex++) {
                    DatasetField field = fields.get(fieldIndex);
                    String value = field.getKind() == FieldKind.MASK
                            ? maskProcessor.process(snapshot, field, rowIndex)
                            : session.encryptToHex(snapshot.valueAt(field, rowIndex));
                    writer.write(value);
                    if (fieldIndex < fields.size() - 1) {
                        writer.write(',');
                    }
                }
                writer.write('\n');
            }
        }
        return targetFile;
    }

    public BaselineValidationReport compare(Path expectedFile, Path actualFile) throws IOException {
        try (BufferedReader expectedReader = Files.newBufferedReader(expectedFile, StandardCharsets.UTF_8);
             BufferedReader actualReader = Files.newBufferedReader(actualFile, StandardCharsets.UTF_8)) {
            long lineNumber = 0L;
            while (true) {
                String expectedLine = expectedReader.readLine();
                String actualLine = actualReader.readLine();
                if (expectedLine == null && actualLine == null) {
                    return BaselineValidationReport.matched(lineNumber, "MATCHED_ORDERED");
                }

                lineNumber++;
                if (expectedLine == null || actualLine == null) {
                    return BaselineValidationReport.mismatched(
                            lineNumber,
                            lineNumber,
                            expectedLine == null ? "<EOF>" : expectedLine,
                            actualLine == null ? "<EOF>" : actualLine,
                            "文件行数不一致"
                    );
                }

                if (!expectedLine.equals(actualLine)) {
                    return BaselineValidationReport.mismatched(
                            lineNumber,
                            lineNumber,
                            expectedLine,
                            actualLine,
                            "第一处不一致的行已定位"
                    );
                }
            }
        }
    }
}

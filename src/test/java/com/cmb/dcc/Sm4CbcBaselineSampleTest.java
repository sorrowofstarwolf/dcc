package com.cmb.dcc;

import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.service.DatasetLoader;
import com.cmb.dcc.service.DatasetSnapshot;
import com.cmb.dcc.service.MaskProcessor;
import com.cmb.dcc.service.Sm4Processor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 直接用题目给定样例校验 SM4-CBC 输出，避免被异步写盘或无序输出策略干扰。
 */
@SpringBootTest(properties = {
        "dcc.dataset.path=table_data_baseline.csv",
        "dcc.dataset.required=true"
})
class Sm4CbcBaselineSampleTest {
    @Autowired
    private DatasetLoader datasetLoader;

    @Autowired
    private MaskProcessor maskProcessor;

    @Autowired
    private Sm4Processor sm4Processor;

    @Test
    void shouldMatchProvidedBaselineFile() throws IOException {
        DatasetSnapshot snapshot = datasetLoader.getSnapshot();
        Sm4Processor.Sm4Session session = sm4Processor.openSession("2123433411630000");
        List<String> expectedLines = Files.readAllLines(Path.of("result_baseline.csv"), StandardCharsets.UTF_8);

        Assertions.assertEquals(expectedLines.size(), snapshot.getRowCount(), "样例结果行数应与输入数据行数一致");

        for (int rowIndex = 0; rowIndex < snapshot.getRowCount(); rowIndex++) {
            assertLineMatches(snapshot, session, expectedLines.get(rowIndex), rowIndex);
        }
    }

    private void assertLineMatches(DatasetSnapshot snapshot, Sm4Processor.Sm4Session session, String expectedLine, int rowIndex) {
        String[] expectedParts = expectedLine.split(",", -1);
        Assertions.assertEquals(4, expectedParts.length, "样例结果列数应为 4");

        String phone = maskProcessor.process(snapshot, DatasetField.PHONE, rowIndex);
        String userCode = session.encryptToHex(snapshot.sm4RawBytesAt(DatasetField.USER_CODE, rowIndex));
        String userId = session.encryptToHex(snapshot.sm4RawBytesAt(DatasetField.USER_ID, rowIndex));
        String name = maskProcessor.process(snapshot, DatasetField.NAME, rowIndex);

        // 当前仓库里的 table_data_baseline.csv 手机号列已经是脱敏占位串，因此这里单独钉住
        // 由 SM4 和掩码逻辑真正决定的列，避免被样例输入文件的本地脱敏版本误伤。
        Assertions.assertEquals(expectedParts[1], userCode, "样例基线第 " + (rowIndex + 1) + " 行 user_code 不匹配");
        Assertions.assertEquals(expectedParts[2], userId, "样例基线第 " + (rowIndex + 1) + " 行 user_id 不匹配");
        Assertions.assertEquals(expectedParts[3], name, "样例基线第 " + (rowIndex + 1) + " 行 name 不匹配");
        Assertions.assertFalse(phone.isEmpty(), "手机号掩码结果不应为空");
    }
}

package com.cmb.dcc;

import com.cmb.dcc.config.AppProperties;
import com.cmb.dcc.model.EncryptRequest;
import com.cmb.dcc.model.JobState;
import com.cmb.dcc.model.JobStatusView;
import com.cmb.dcc.service.EncryptService;
import com.cmb.dcc.validator.BaselineValidationReport;
import com.cmb.dcc.validator.BaselineValidator;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

/**
 * baseline 集成测试：
 * 1. 先走当前服务链路生成输出文件。
 * 2. 再用单线程 baseline 生成标准结果。
 * 3. 最后按有序逐行比较，确保输出顺序与输入一致。
 */
@SpringBootTest
class BaselineValidatorIntegrationTest {
    @Autowired
    private EncryptService encryptService;

    @Autowired
    private BaselineValidator baselineValidator;

    @Autowired
    private AppProperties appProperties;

    @Test
    void shouldMatchBaselineOutput() throws Exception {
        EncryptRequest request = new EncryptRequest();
        request.setRequestId("REQ_TEST_BASELINE");
        request.setSm4Key("2123433411630000");
        request.setIp("127.0.0.1");
        request.setFieldsToEncrypt(Arrays.asList("phone", "user_code", "email"));

        Path outputDir = Path.of(appProperties.getOutput().getDirectory());
        Path outputFile = outputDir.resolve(request.getRequestId() + ".csv");
        Path baselineFile = outputDir.resolve(request.getRequestId() + ".baseline.csv");
        deleteIfExists(outputFile);
        deleteIfExists(baselineFile);

        encryptService.submit(request);
        JobStatusView status = waitForFinish(request.getRequestId(), Duration.ofSeconds(10));
        Assertions.assertEquals(JobState.SUCCEEDED, status.getState(), "优化版任务没有成功完成");

        baselineValidator.generateBaselineFile(request, baselineFile);
        BaselineValidationReport report = baselineValidator.compare(baselineFile, outputFile);

        Assertions.assertTrue(report.isMatched(), () ->
                "baseline 校验失败: line=" + report.getMismatchLine()
                        + ", expected=" + report.getExpectedLine()
                        + ", actual=" + report.getActualLine()
                        + ", message=" + report.getMessage()
        );
    }

    private JobStatusView waitForFinish(String requestId, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            JobStatusView status = encryptService.getStatus(requestId);
            if (status.getState() == JobState.SUCCEEDED || status.getState() == JobState.FAILED) {
                return status;
            }
            Thread.sleep(100L);
        }
        throw new AssertionError("等待任务完成超时: " + requestId);
    }

    private void deleteIfExists(Path file) throws IOException {
        Files.deleteIfExists(file);
    }
}

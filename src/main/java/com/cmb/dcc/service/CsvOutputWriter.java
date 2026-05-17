package com.cmb.dcc.service;

import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

@Component
public class CsvOutputWriter {
    public void write(Path target, List<byte[]> chunks) throws IOException {
        Files.createDirectories(target.getParent());

        // 当前阶段优先保证压测和性能分析稳定，因此直接写正式文件，避免 Windows 下 tmp 重命名失败干扰结果。
        try (OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(
                target,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        ))) {
            for (byte[] chunk : chunks) {
                // 按 chunk 顺序写入正式文件，保证输出结果与输入行顺序一致。
                outputStream.write(chunk);
            }
            outputStream.flush();
        }
    }
}

package com.cmb.dcc.service;

import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;

@Component
public class CsvOutputWriter {
    public void write(Path target, List<byte[]> chunks) throws IOException {
        Files.createDirectories(target.getParent());
        Path tempFile = target.resolveSibling(target.getFileName() + ".tmp");

        try (OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(
                tempFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        ))) {
            for (byte[] chunk : chunks) {
                // 按 chunk 顺序写入临时文件，避免打乱行顺序。
                outputStream.write(chunk);
            }
            outputStream.flush();
        }
        // 先写临时文件，再原子替换正式文件，避免校验程序读到半成品。
        Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

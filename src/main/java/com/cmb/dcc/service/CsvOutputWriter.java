package com.cmb.dcc.service;

import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

@Component
public class CsvOutputWriter {
    public ChunkOutput open(Path target) throws IOException {
        Files.createDirectories(target.getParent());
        // 当前优先保证结果文件稳定写出，避免 Windows 下 rename 抖动影响验证。
        OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(
                target,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        ));
        return new ChunkOutput(outputStream);
    }

    public static final class ChunkOutput implements AutoCloseable {
        private final OutputStream outputStream;

        private ChunkOutput(OutputStream outputStream) {
            this.outputStream = outputStream;
        }

        public void write(byte[] chunkBytes) throws IOException {
            outputStream.write(chunkBytes);
        }

        @Override
        public void close() throws IOException {
            outputStream.flush();
            outputStream.close();
        }
    }
}

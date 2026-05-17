package com.cmb.dcc.service;

import com.cmb.dcc.util.HexUtils;
import org.bouncycastle.crypto.engines.SM4Engine;
import org.bouncycastle.crypto.params.KeyParameter;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@Component
public class Sm4Processor {
    public Sm4Session openSession(String key) {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length != 16) {
            throw new IllegalArgumentException("SM4 key must be 16 bytes");
        }
        return new Sm4Session(keyBytes);
    }

    public static class Sm4Session {
        private final byte[] keyBytes;
        private final SM4Engine engine;
        private byte[] paddedBuffer = new byte[16];
        private byte[] encryptedBuffer = new byte[16];

        private Sm4Session(byte[] keyBytes) {
            this.keyBytes = Arrays.copyOf(keyBytes, keyBytes.length);
            this.engine = new SM4Engine();
            this.engine.init(true, new KeyParameter(this.keyBytes));
        }

        public String encryptToHex(String plainText) {
            return encryptToHex(plainText.getBytes(StandardCharsets.UTF_8));
        }

        public String encryptToHex(byte[] plainBytes) {
            int encryptedLength = encrypt(plainBytes);
            return HexUtils.toHex(Arrays.copyOf(encryptedBuffer, encryptedLength));
        }

        public byte[] encryptToHexBytes(byte[] plainBytes) {
            int encryptedLength = encrypt(plainBytes);
            return HexUtils.toHexBytes(Arrays.copyOf(encryptedBuffer, encryptedLength));
        }

        public void appendEncryptedHex(byte[] plainBytes, ChunkBytesBuffer buffer) {
            int encryptedLength = encrypt(plainBytes);
            buffer.appendHex(encryptedBuffer, encryptedLength);
        }

        private int encrypt(byte[] plainBytes) {
            int blocks = Math.max(1, (plainBytes.length + 15) / 16);
            // 这里先按 16 字节块做零填充，后续需要和比赛 baseline 再做严格对齐。
            int paddedLength = blocks * 16;
            ensureWorkBufferCapacity(paddedLength);
            Arrays.fill(paddedBuffer, 0, paddedLength, (byte) 0);
            System.arraycopy(plainBytes, 0, paddedBuffer, 0, plainBytes.length);

            for (int offset = 0; offset < paddedLength; offset += 16) {
                // SM4 按块处理，最终统一转十六进制输出。
                engine.processBlock(paddedBuffer, offset, encryptedBuffer, offset);
            }
            return paddedLength;
        }

        private void ensureWorkBufferCapacity(int requiredLength) {
            if (paddedBuffer.length < requiredLength) {
                paddedBuffer = new byte[requiredLength];
            }
            if (encryptedBuffer.length < requiredLength) {
                encryptedBuffer = new byte[requiredLength];
            }
        }
    }
}

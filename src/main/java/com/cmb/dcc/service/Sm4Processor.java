package com.cmb.dcc.service;

import com.cmb.dcc.util.HexUtils;
import org.bouncycastle.crypto.engines.SM4Engine;
import org.bouncycastle.crypto.params.KeyParameter;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@Component
public class Sm4Processor {
    /**
     * 竞赛固定 IV，按 UTF-8 16 字节参与 CBC 首块异或。
     */
    private static final byte[] FIXED_IV = "1234567890123456".getBytes(StandardCharsets.UTF_8);

    public Sm4Session openSession(String key) {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length != 16) {
            throw new IllegalArgumentException("SM4 key must be 16 bytes");
        }
        return new Sm4Session(keyBytes);
    }

    public static class Sm4Session {
        private final byte[] keyBytes;
        private final byte[] ivBytes;
        private final SM4Engine engine;
        private byte[] paddedBuffer = new byte[16];
        private byte[] encryptedBuffer = new byte[16];

        private Sm4Session(byte[] keyBytes) {
            this.keyBytes = Arrays.copyOf(keyBytes, keyBytes.length);
            this.ivBytes = Arrays.copyOf(FIXED_IV, FIXED_IV.length);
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
            int blocks = (plainBytes.length / 16) + 1;
            // 样例基线对应的是 CBC + PKCS5/PKCS7Padding，长度恰好是块大小时也要补一整块。
            int paddedLength = blocks * 16;
            ensureWorkBufferCapacity(paddedLength);
            System.arraycopy(plainBytes, 0, paddedBuffer, 0, plainBytes.length);
            byte paddingValue = (byte) (paddedLength - plainBytes.length);
            Arrays.fill(paddedBuffer, plainBytes.length, paddedLength, paddingValue);

            for (int offset = 0; offset < paddedLength; offset += 16) {
                xorWithPreviousCipherBlock(offset);
                // SM4-CBC 逐块加密，前一块密文直接复用当前缓冲参与下一块链式异或。
                engine.processBlock(paddedBuffer, offset, encryptedBuffer, offset);
            }
            return paddedLength;
        }

        private void xorWithPreviousCipherBlock(int offset) {
            if (offset == 0) {
                for (int i = 0; i < 16; i++) {
                    paddedBuffer[i] ^= ivBytes[i];
                }
                return;
            }

            int previousOffset = offset - 16;
            for (int i = 0; i < 16; i++) {
                paddedBuffer[offset + i] ^= encryptedBuffer[previousOffset + i];
            }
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

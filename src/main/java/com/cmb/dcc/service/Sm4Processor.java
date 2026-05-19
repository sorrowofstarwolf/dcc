package com.cmb.dcc.service;

import com.cmb.dcc.util.HexUtils;
import org.bouncycastle.crypto.engines.SM4Engine;
import org.bouncycastle.crypto.params.KeyParameter;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@Component
public class Sm4Processor {
    private static final byte[] FIXED_IV = "1234567890123456".getBytes(StandardCharsets.UTF_8);

    public static byte[] prepareCbcInput(byte[] plainBytes) {
        int blocks = (plainBytes.length / 16) + 1;
        int paddedLength = blocks * 16;
        byte[] prepared = new byte[paddedLength];
        System.arraycopy(plainBytes, 0, prepared, 0, plainBytes.length);
        byte paddingValue = (byte) (paddedLength - plainBytes.length);
        Arrays.fill(prepared, plainBytes.length, paddedLength, paddingValue);
        for (int i = 0; i < 16; i++) {
            prepared[i] ^= FIXED_IV[i];
        }
        return prepared;
    }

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

        public void appendPreparedEncryptedHex(byte[] preparedCbcInput, ChunkBytesBuffer buffer) {
            int encryptedLength = encryptPrepared(preparedCbcInput, 0, preparedCbcInput.length);
            buffer.appendHex(encryptedBuffer, encryptedLength);
        }

        public void appendPreparedEncryptedHex(byte[] preparedCbcInput, int inputOffset, int inputLength,
                                               ChunkBytesBuffer buffer) {
            int encryptedLength = encryptPrepared(preparedCbcInput, inputOffset, inputLength);
            buffer.appendHex(encryptedBuffer, encryptedLength);
        }

        private int encryptPrepared(byte[] preparedCbcInput, int inputOffset, int inputLength) {
            int encryptedLength = inputLength;
            ensureWorkBufferCapacity(encryptedLength);
            engine.processBlock(preparedCbcInput, inputOffset, encryptedBuffer, 0);

            for (int offset = 16; offset < encryptedLength; offset += 16) {
                int previousOffset = offset - 16;
                for (int i = 0; i < 16; i++) {
                    paddedBuffer[offset + i] =
                            (byte) (preparedCbcInput[inputOffset + offset + i] ^ encryptedBuffer[previousOffset + i]);
                }
                engine.processBlock(paddedBuffer, offset, encryptedBuffer, offset);
            }
            return encryptedLength;
        }

        private int encrypt(byte[] plainBytes) {
            if (plainBytes.length < 16) {
                return encryptOnePaddedBlock(plainBytes);
            }
            if (plainBytes.length < 32) {
                return encryptTwoPaddedBlocks(plainBytes);
            }

            int blocks = (plainBytes.length / 16) + 1;
            int paddedLength = blocks * 16;
            ensureWorkBufferCapacity(paddedLength);
            System.arraycopy(plainBytes, 0, paddedBuffer, 0, plainBytes.length);
            byte paddingValue = (byte) (paddedLength - plainBytes.length);
            Arrays.fill(paddedBuffer, plainBytes.length, paddedLength, paddingValue);

            for (int offset = 0; offset < paddedLength; offset += 16) {
                xorWithPreviousCipherBlock(offset);
                engine.processBlock(paddedBuffer, offset, encryptedBuffer, offset);
            }
            return paddedLength;
        }

        private int encryptOnePaddedBlock(byte[] plainBytes) {
            ensureWorkBufferCapacity(16);
            int paddingValue = 16 - plainBytes.length;
            int i = 0;
            for (; i < plainBytes.length; i++) {
                paddedBuffer[i] = (byte) (plainBytes[i] ^ ivBytes[i]);
            }
            for (; i < 16; i++) {
                paddedBuffer[i] = (byte) (paddingValue ^ ivBytes[i]);
            }
            engine.processBlock(paddedBuffer, 0, encryptedBuffer, 0);
            return 16;
        }

        private int encryptTwoPaddedBlocks(byte[] plainBytes) {
            ensureWorkBufferCapacity(32);
            for (int i = 0; i < 16; i++) {
                paddedBuffer[i] = (byte) (plainBytes[i] ^ ivBytes[i]);
            }
            engine.processBlock(paddedBuffer, 0, encryptedBuffer, 0);

            int secondBlockPlainLength = plainBytes.length - 16;
            int paddingValue = 16 - secondBlockPlainLength;
            int secondOffset = 16;
            int i = 0;
            for (; i < secondBlockPlainLength; i++) {
                paddedBuffer[secondOffset + i] = (byte) (plainBytes[secondOffset + i] ^ encryptedBuffer[i]);
            }
            for (; i < 16; i++) {
                paddedBuffer[secondOffset + i] = (byte) (paddingValue ^ encryptedBuffer[i]);
            }
            engine.processBlock(paddedBuffer, secondOffset, encryptedBuffer, secondOffset);
            return 32;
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

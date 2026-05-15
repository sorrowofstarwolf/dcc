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

        private Sm4Session(byte[] keyBytes) {
            this.keyBytes = Arrays.copyOf(keyBytes, keyBytes.length);
        }

        public String encryptToHex(String plainText) {
            byte[] input = plainText.getBytes(StandardCharsets.UTF_8);
            int blocks = Math.max(1, (input.length + 15) / 16);
            // 这里先按 16 字节块做零填充，后续需要和比赛 baseline 再做严格对齐。
            byte[] padded = new byte[blocks * 16];
            System.arraycopy(input, 0, padded, 0, input.length);

            SM4Engine engine = new SM4Engine();
            engine.init(true, new KeyParameter(keyBytes));

            byte[] encrypted = new byte[padded.length];
            for (int offset = 0; offset < padded.length; offset += 16) {
                // SM4 按块处理，最后统一转十六进制输出。
                engine.processBlock(padded, offset, encrypted, offset);
            }
            return HexUtils.toHex(encrypted);
        }
    }
}

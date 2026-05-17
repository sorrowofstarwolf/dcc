package com.cmb.dcc.util;

import java.nio.charset.StandardCharsets;

public final class HexUtils {
    // 预定义十六进制字符表，避免频繁走通用格式化逻辑。
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final byte[] HEX_BYTES = "0123456789ABCDEF".getBytes(StandardCharsets.US_ASCII);

    private HexUtils() {
    }

    public static String toHex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            chars[i * 2] = HEX[value >>> 4];
            chars[i * 2 + 1] = HEX[value & 0x0F];
        }
        return new String(chars);
    }

    public static byte[] toHexBytes(byte[] bytes) {
        byte[] hex = new byte[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            hex[i * 2] = HEX_BYTES[value >>> 4];
            hex[i * 2 + 1] = HEX_BYTES[value & 0x0F];
        }
        return hex;
    }
}

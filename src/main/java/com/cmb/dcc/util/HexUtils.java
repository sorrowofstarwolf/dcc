package com.cmb.dcc.util;

public final class HexUtils {
    // 预定义十六进制字符表，避免频繁调用通用格式化 API。
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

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
}

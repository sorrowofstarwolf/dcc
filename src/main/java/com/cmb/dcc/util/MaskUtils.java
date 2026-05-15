package com.cmb.dcc.util;

public final class MaskUtils {
    private MaskUtils() {
    }

    public static String mask(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.length() <= 6) {
            // 题目要求：长度小于等于 6 时，输出首字 + 5 个 #。
            return value.charAt(0) + "#####";
        }
        // 题目要求：长度大于 6 时，输出首字 + 4 个 # + 尾字。
        return value.charAt(0) + "####" + value.charAt(value.length() - 1);
    }
}

package com.cmb.dcc.service;

import java.util.Arrays;

final class ChunkBytesBuffer {
    private static final byte[] HEX = "0123456789ABCDEF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private byte[] bytes;
    private int length;

    ChunkBytesBuffer(int initialCapacity) {
        this.bytes = new byte[Math.max(16, initialCapacity)];
    }

    void append(byte value) {
        ensureCapacity(length + 1);
        bytes[length++] = value;
    }

    void append(byte[] value) {
        ensureCapacity(length + value.length);
        System.arraycopy(value, 0, bytes, length, value.length);
        length += value.length;
    }

    void appendHex(byte[] value, int valueLength) {
        ensureCapacity(length + valueLength * 2);
        for (int i = 0; i < valueLength; i++) {
            int current = value[i] & 0xFF;
            bytes[length++] = HEX[current >>> 4];
            bytes[length++] = HEX[current & 0x0F];
        }
    }

    byte[] toByteArray() {
        return Arrays.copyOf(bytes, length);
    }

    private void ensureCapacity(int minCapacity) {
        if (bytes.length >= minCapacity) {
            return;
        }
        int capacity = bytes.length;
        while (capacity < minCapacity) {
            capacity = capacity << 1;
        }
        byte[] expanded = new byte[capacity];
        System.arraycopy(bytes, 0, expanded, 0, length);
        bytes = expanded;
    }
}

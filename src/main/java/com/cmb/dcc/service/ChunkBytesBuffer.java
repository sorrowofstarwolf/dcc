package com.cmb.dcc.service;

final class ChunkBytesBuffer {
    private static final byte[] HEX = "0123456789ABCDEF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private byte[] bytes = new byte[16 * 1024];
    private int length;

    void reset(int minCapacity) {
        if (bytes.length < minCapacity) {
            int capacity = bytes.length;
            while (capacity < minCapacity) {
                capacity = capacity << 1;
            }
            bytes = new byte[capacity];
        }
        length = 0;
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
        byte[] rendered = new byte[length];
        System.arraycopy(bytes, 0, rendered, 0, length);
        return rendered;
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

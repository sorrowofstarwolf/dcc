package com.cmb.dcc.service;

final class Sm4PreparedColumn {
    private final byte[] bytes;
    private final int[] offsets;
    private final short[] lengths;

    Sm4PreparedColumn(byte[][] values) {
        this.offsets = new int[values.length];
        this.lengths = new short[values.length];

        int totalLength = 0;
        for (int i = 0; i < values.length; i++) {
            offsets[i] = totalLength;
            lengths[i] = (short) values[i].length;
            totalLength += values[i].length;
        }

        this.bytes = new byte[totalLength];
        for (int i = 0; i < values.length; i++) {
            System.arraycopy(values[i], 0, bytes, offsets[i], values[i].length);
        }
    }

    byte[] bytes() {
        return bytes;
    }

    int offsetAt(int rowIndex) {
        return offsets[rowIndex];
    }

    int lengthAt(int rowIndex) {
        return lengths[rowIndex] & 0xFFFF;
    }
}

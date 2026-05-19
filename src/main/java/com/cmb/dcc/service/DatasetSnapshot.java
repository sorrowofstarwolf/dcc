package com.cmb.dcc.service;

import com.cmb.dcc.model.DatasetField;
import com.cmb.dcc.model.FieldKind;

import java.util.EnumMap;
import java.util.Map;

public class DatasetSnapshot {
    // 采用按列存储，减少逐行对象创建和遍历时的指针跳转。
    private final int rowCount;
    private final EnumMap<DatasetField, String[]> rawColumns;
    private final EnumMap<DatasetField, String[]> maskedColumns;
    private final EnumMap<DatasetField, byte[][]> maskedBytes;
    private final EnumMap<DatasetField, byte[][]> sm4RawBytes;
    private final EnumMap<DatasetField, Sm4PreparedColumn> sm4PreparedInputs;

    public DatasetSnapshot(int rowCount, EnumMap<DatasetField, String[]> rawColumns,
                           EnumMap<DatasetField, String[]> maskedColumns,
                           EnumMap<DatasetField, byte[][]> maskedBytes,
                           EnumMap<DatasetField, byte[][]> sm4RawBytes,
                           EnumMap<DatasetField, Sm4PreparedColumn> sm4PreparedInputs) {
        this.rowCount = rowCount;
        this.rawColumns = rawColumns;
        this.maskedColumns = maskedColumns;
        this.maskedBytes = maskedBytes;
        this.sm4RawBytes = sm4RawBytes;
        this.sm4PreparedInputs = sm4PreparedInputs;
    }

    public int getRowCount() {
        return rowCount;
    }

    public String valueAt(DatasetField field, int rowIndex) {
        return rawColumns.get(field)[rowIndex];
    }

    public String maskedValueAt(DatasetField field, int rowIndex) {
        return maskedColumns.get(field)[rowIndex];
    }

    public byte[] maskedBytesAt(DatasetField field, int rowIndex) {
        if (field.getKind() != FieldKind.MASK) {
            throw new IllegalArgumentException("Field is not a mask field: " + field.getFieldName());
        }
        return maskedBytes.get(field)[rowIndex];
    }

    public byte[] sm4RawBytesAt(DatasetField field, int rowIndex) {
        if (field.getKind() != FieldKind.SM4) {
            throw new IllegalArgumentException("Field is not an SM4 field: " + field.getFieldName());
        }
        return sm4RawBytes.get(field)[rowIndex];
    }

    public Sm4PreparedColumn sm4PreparedColumn(DatasetField field) {
        if (field.getKind() != FieldKind.SM4) {
            throw new IllegalArgumentException("Field is not an SM4 field: " + field.getFieldName());
        }
        return sm4PreparedInputs.get(field);
    }

    public Map<DatasetField, String[]> getRawColumns() {
        return rawColumns;
    }

    public Map<DatasetField, byte[][]> getMaskedBytes() {
        return maskedBytes;
    }

    public Map<DatasetField, byte[][]> getSm4RawBytes() {
        return sm4RawBytes;
    }

    public Map<DatasetField, Sm4PreparedColumn> getSm4PreparedInputs() {
        return sm4PreparedInputs;
    }
}

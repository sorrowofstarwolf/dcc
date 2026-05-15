package com.cmb.dcc.service;

import com.cmb.dcc.model.DatasetField;

import java.util.EnumMap;
import java.util.Map;

public class DatasetSnapshot {
    // 采用按列存储，减少逐行对象创建和遍历时的指针跳转。
    private final int rowCount;
    private final EnumMap<DatasetField, String[]> rawColumns;
    private final EnumMap<DatasetField, String[]> maskedColumns;

    public DatasetSnapshot(int rowCount, EnumMap<DatasetField, String[]> rawColumns,
                           EnumMap<DatasetField, String[]> maskedColumns) {
        this.rowCount = rowCount;
        this.rawColumns = rawColumns;
        this.maskedColumns = maskedColumns;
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

    public Map<DatasetField, String[]> getRawColumns() {
        return rawColumns;
    }
}

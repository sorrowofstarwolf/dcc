package com.cmb.dcc.service;

import com.cmb.dcc.model.DatasetField;
import org.springframework.stereotype.Component;

@Component
public class MaskProcessor {
    public String process(DatasetSnapshot snapshot, DatasetField field, int rowIndex) {
        // 掩码结果已经预计算，这里只做 O(1) 读取。
        return snapshot.maskedValueAt(field, rowIndex);
    }
}

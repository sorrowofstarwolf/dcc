package com.cmb.dcc.model;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public enum DatasetField {
    USER_ID("user_id", FieldKind.SM4),
    SERIAL_NO("serial_no", FieldKind.SM4),
    USER_CODE("user_code", FieldKind.SM4),
    BUSINESS_KEY("business_key", FieldKind.SM4),
    ID_CARD("id_card", FieldKind.MASK),
    PHONE("phone", FieldKind.MASK),
    NAME("name", FieldKind.MASK),
    EMAIL("email", FieldKind.MASK),
    DEVICE_ID("device_id", FieldKind.SM4),
    TRANS_ID("trans_id", FieldKind.SM4),
    SECRET_CODE("secret_code", FieldKind.SM4);

    private static final Map<String, DatasetField> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(DatasetField::getFieldName, Function.identity()));

    private final String fieldName;
    private final FieldKind kind;

    DatasetField(String fieldName, FieldKind kind) {
        this.fieldName = fieldName;
        this.kind = kind;
    }

    public String getFieldName() {
        return fieldName;
    }

    public FieldKind getKind() {
        return kind;
    }

    public static DatasetField fromName(String fieldName) {
        DatasetField field = BY_NAME.get(fieldName);
        if (field == null) {
            throw new IllegalArgumentException("Unsupported field: " + fieldName);
        }
        return field;
    }
}

package com.cmb.dcc.model;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.Pattern;

import java.util.List;

public class EncryptRequest {
    @NotBlank
    private String requestId;

    @NotBlank
    @Pattern(regexp = ".{16}", message = "sm4Key must be 16 characters")
    private String sm4Key;

    private String ip;

    @NotEmpty
    private List<@NotBlank String> fieldsToEncrypt;

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getSm4Key() {
        return sm4Key;
    }

    public void setSm4Key(String sm4Key) {
        this.sm4Key = sm4Key;
    }

    public String getIp() {
        return ip;
    }

    public void setIp(String ip) {
        this.ip = ip;
    }

    public List<String> getFieldsToEncrypt() {
        return fieldsToEncrypt;
    }

    public void setFieldsToEncrypt(List<String> fieldsToEncrypt) {
        this.fieldsToEncrypt = fieldsToEncrypt;
    }
}

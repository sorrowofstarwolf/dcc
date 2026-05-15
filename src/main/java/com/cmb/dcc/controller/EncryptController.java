package com.cmb.dcc.controller;

import com.cmb.dcc.model.EncryptRequest;
import com.cmb.dcc.model.JobStatusView;
import com.cmb.dcc.service.EncryptService;
import javax.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping
public class EncryptController {
    private final EncryptService encryptService;

    public EncryptController(EncryptService encryptService) {
        this.encryptService = encryptService;
    }

    @PostMapping("/encrypt")
    public ResponseEntity<Map<String, Object>> encrypt(@Valid @RequestBody EncryptRequest request) {
        // 接口层只负责接收、校验和入队，不做重计算。
        encryptService.submit(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "requestId", request.getRequestId(),
                "status", "QUEUED"
        ));
    }

    @GetMapping("/debug/job/{requestId}")
    public JobStatusView getJob(@PathVariable String requestId) {
        // 查询单个任务的状态与耗时，便于联调和排障。
        return encryptService.getStatus(requestId);
    }

    @GetMapping("/debug/queue")
    public Map<String, Object> queueInfo() {
        // 查看当前排队深度、活跃任务数和数据集行数。
        return encryptService.queueInfo();
    }
}

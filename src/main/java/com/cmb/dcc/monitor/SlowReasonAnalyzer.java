package com.cmb.dcc.monitor;

import org.springframework.stereotype.Component;

@Component
public class SlowReasonAnalyzer {
    public String analyze(JobMetrics metrics, int queueSize) {
        // 这里先给出一版轻量规则，后续可以接入更多运行指标继续细化判断。
        if (metrics.getWriteMs() > metrics.getComputeMs() && metrics.getWriteMs() > 1000) {
            return "IO_BOUND_OUTPUT";
        }
        if (queueSize > 0 && metrics.getQueueWaitMs() > metrics.getComputeMs()) {
            return "QUEUE_PRESSURE";
        }
        if (metrics.getComputeMs() >= metrics.getWriteMs()) {
            return "CPU_BOUND_SM4";
        }
        return "MIXED";
    }
}

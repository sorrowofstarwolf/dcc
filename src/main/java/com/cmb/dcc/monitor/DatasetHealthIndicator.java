package com.cmb.dcc.monitor;

import com.cmb.dcc.service.DatasetLoader;
import com.cmb.dcc.service.DatasetSnapshot;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class DatasetHealthIndicator implements HealthIndicator {
    private final DatasetLoader datasetLoader;

    public DatasetHealthIndicator(DatasetLoader datasetLoader) {
        this.datasetLoader = datasetLoader;
    }

    @Override
    public Health health() {
        DatasetSnapshot snapshot = datasetLoader.getSnapshot();
        if (snapshot == null || snapshot.getRowCount() == 0) {
            // 未加载数据集时标记为 DOWN，这样比赛部署时一眼就能看出问题。
            return Health.down()
                    .withDetail("datasetLoaded", false)
                    .withDetail("rowCount", snapshot == null ? 0 : snapshot.getRowCount())
                    .build();
        }
        return Health.up()
                .withDetail("datasetLoaded", true)
                .withDetail("rowCount", snapshot.getRowCount())
                .build();
    }
}

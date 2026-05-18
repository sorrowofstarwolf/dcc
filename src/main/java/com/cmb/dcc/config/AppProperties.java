package com.cmb.dcc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dcc")
public class AppProperties {
    // 统一收敛数据集、输出目录和执行参数，方便比赛环境调参与切换样例数据。
    private final Dataset dataset = new Dataset();
    private final Output output = new Output();
    private final Executor executor = new Executor();

    public Dataset getDataset() {
        return dataset;
    }

    public Output getOutput() {
        return output;
    }

    public Executor getExecutor() {
        return executor;
    }

    public static class Dataset {
        // 原始 CSV 的绝对路径或相对路径。
        private String path = "";
        // 为 true 时，如果数据集不存在则启动失败。
        private boolean required = false;

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public boolean isRequired() {
            return required;
        }

        public void setRequired(boolean required) {
            this.required = required;
        }
    }

    public static class Output {
        // 结果文件输出目录。
        private String directory = "output";

        public String getDirectory() {
            return directory;
        }

        public void setDirectory(String directory) {
            this.directory = directory;
        }
    }

    public static class Executor {
        // chunk 计算线程数，默认跟随 CPU 核数。
        private int workers = Math.max(2, Runtime.getRuntime().availableProcessors());
        // 同时允许进入完整重计算阶段的请求数。
        private int activeHeavyJobs = 2;
        // 独立写线程池大小，用于把写盘从重计算线程里解耦出来。
        private int writeWorkers = 2;
        // 请求排队容量，避免重任务无限堆积。
        private int queueCapacity = 128;
        // 单个 chunk 处理的行数。
        private int chunkSize = 5000;
        // 单个请求的写队列容量，用于限制计算和写盘之间的缓冲堆积。
        private int writeQueueCapacity = 8;

        public int getWorkers() {
            return workers;
        }

        public void setWorkers(int workers) {
            this.workers = workers;
        }

        public int getActiveHeavyJobs() {
            return activeHeavyJobs;
        }

        public void setActiveHeavyJobs(int activeHeavyJobs) {
            this.activeHeavyJobs = activeHeavyJobs;
        }

        public int getWriteWorkers() {
            return writeWorkers;
        }

        public void setWriteWorkers(int writeWorkers) {
            this.writeWorkers = writeWorkers;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
        }

        public int getChunkSize() {
            return chunkSize;
        }

        public void setChunkSize(int chunkSize) {
            this.chunkSize = chunkSize;
        }

        public int getWriteQueueCapacity() {
            return writeQueueCapacity;
        }

        public void setWriteQueueCapacity(int writeQueueCapacity) {
            this.writeQueueCapacity = writeQueueCapacity;
        }
    }
}

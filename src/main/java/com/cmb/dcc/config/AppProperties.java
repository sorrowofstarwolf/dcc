package com.cmb.dcc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dcc")
public class AppProperties {
    // 数据集、输出目录和执行器参数统一收敛到这里，便于比赛时调参。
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
        // 输出目录，默认写到项目下的 output 目录。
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
        // 同时允许进入完整 30 万行处理流程的重任务数。
        private int activeHeavyJobs = 2;
        // 请求排队容量，避免 100 个重任务同时压垮机器。
        private int queueCapacity = 128;
        // 单次 chunk 处理的行数，后续可通过压测继续调优。
        private int chunkSize = 5000;

        public int getWorkers() {
            return workers;
        }

        public void setWorkers(int workers) {
            this.workers = workers;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public int getActiveHeavyJobs() {
            return activeHeavyJobs;
        }

        public void setActiveHeavyJobs(int activeHeavyJobs) {
            this.activeHeavyJobs = activeHeavyJobs;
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
    }
}

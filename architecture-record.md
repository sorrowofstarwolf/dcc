# 当前程序架构记录

## 1. 当前目标

当前代码的正式目标是：

- 在 `4C8G` 机器上处理固定 CSV 数据集
- 支持高并发请求进入，但限制真正进入重计算阶段的请求数
- 对指定字段执行 `SM4-CBC` 或掩码脱敏
- 输出结果文件时，**行顺序必须与输入一致**
- 保持结果正确、结构清晰、便于后续替换比赛提供的 `SM4` 实现

这份文档只描述当前保留的正式设计，不再记录已经废弃的乱序输出实验路径。

## 2. 整体执行链路

当前主链路如下：

```text
HTTP 请求
-> 请求入队
-> dispatcher 发放重任务执行资格
-> heavy job worker 执行单个完整请求
-> chunkExecutor 并行计算多个 chunk
-> 按 chunk 原始顺序写出 CSV
-> 请求完成
```

其中，允许“计算阶段并行”，但不允许“输出顺序乱序”。

## 3. 模块划分

### 3.1 数据预加载层

核心文件：

- [DatasetLoader.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetLoader.java:1)
- [DatasetSnapshot.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetSnapshot.java:1)

职责：

- 启动时一次性读取 CSV
- 按列缓存原始数据
- 为掩码字段预计算最终输出
- 为 `SM4` 字段缓存原始 `UTF-8 byte[]`

当前缓存分为三类：

1. `rawColumns`
   主要用于 baseline 校验和兼容逻辑
2. `maskedBytes`
   掩码字段启动时就计算好最终输出 `byte[][]`
3. `sm4RawBytes`
   `SM4` 字段启动时缓存原始 `UTF-8 byte[][]`

### 3.2 字段处理层

核心文件：

- [MaskProcessor.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/MaskProcessor.java:1)
- [Sm4Processor.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/Sm4Processor.java:1)

职责：

- `MaskProcessor` 直接返回预计算掩码结果
- `Sm4Processor` 封装 `SM4-CBC`

当前 `SM4` 规则：

- 模式：`SM4-CBC`
- IV：固定字符串 `1234567890123456`
- padding：按样例对齐为 `PKCS5/PKCS7`
- 输出：大写十六进制字符串/字节

这层是当前算法适配边界。后续如果比赛给了新 `SM4` 库，优先只替换这里。

### 3.3 请求调度层

核心文件：

- [EncryptService.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/EncryptService.java:1)
- [ExecutorConfig.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/ExecutorConfig.java:1)
- [AppProperties.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/AppProperties.java:1)

职责：

- 请求先进入有界队列
- dispatcher 只负责控流和投递
- `activeHeavyJobs` 限制同时进入完整重计算阶段的请求数
- 写文件由独立写线程池处理

保留这层的原因：

- `100` 并发请求不能都同时推进完整 `30 万行` 处理
- 否则 4 核机器会被线程争抢和调度抖动拖垮

### 3.4 chunk 执行层

核心文件：

- [ChunkedExecutor.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkedExecutor.java:1)
- [ChunkBytesBuffer.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkBytesBuffer.java:1)
- [ChunkBufferPool.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkBufferPool.java:1)
- [ChunkBufferLease.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkBufferLease.java:1)

职责：

- 把单个请求拆成多个 chunk
- chunk 并行计算
- 每个 chunk 渲染出一段 CSV 字节结果
- **完成后按 chunk 原始序号重新排好，再统一写出**

这里是当前最容易让人误解的地方：

- `chunk` 的**计算顺序可以乱**
- 但 `chunk` 的**写出顺序必须按原始顺序**

也就是说，当前策略是：

`并行算 + 顺序写`

不是：

`并行算 + 谁先好谁先写`

### 3.5 写文件与指标层

核心文件：

- [CsvOutputWriter.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/CsvOutputWriter.java:1)
- [JobMetrics.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/monitor/JobMetrics.java:1)
- [JobStatusView.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/model/JobStatusView.java:1)

职责：

- 把 chunk 字节结果顺序写入最终 CSV
- 记录 `queueWaitMs`、`computeMs`、`chunkRenderMs`、`writeMs` 等指标

当前为了避开 Windows 上 `.tmp -> .csv` 的不稳定问题，结果文件采用“直接写正式文件”的方式。

## 4. 当前保留的正式设计

当前正式设计可以总结成一句话：

**预加载数据 + 限重任务 + chunk 并行计算 + 按原始顺序写出 + `SM4-CBC` 独立适配层**

这是当前应该继续维护和优化的主线。

## 5. 当前已收口的实验结论

以下方向已经不再作为正式主方案：

- 放开行顺序的“无序输出”方案
- 依赖 `chunkInFlightLimit` 的旧实验配置
- 与当前 `SM4` 库强绑定、但收益不稳定的细粒度微优化

原因分别是：

- 竞赛要求输出行顺序与输入一致
- `chunkInFlightLimit` 已不在当前主链路中生效
- 这类微优化会降低代码清晰度，而且比赛库可能会更换

## 6. 当前推荐关注点

如果继续迭代，建议优先关注：

1. `ChunkedExecutor` 内部复制和缓冲使用是否还能继续简化
2. `EncryptService` 的重任务调度是否还能更稳定
3. `Sm4Processor` 作为适配层的可替换性
4. 配置与代码是否始终保持一致，不再保留废弃实验参数

## 7. 当前结论

当前代码确实经历了多轮性能实验，因此实现里还保留了一些“为了实验存在的结构”，例如：

- 独立写线程
- chunk 缓冲租约
- 更细的运行指标

这些结构本身未必错误，但正式主线现在已经明确：

**顺序必须正确，算法必须对齐样例，优化必须建立在这两点之上。**

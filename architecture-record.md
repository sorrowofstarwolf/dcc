# 当前最优实现记录

## 1. 当前目标

本项目的当前实现目标是：

- 在 `4C8G` 机器上处理固定 `30 万行` CSV 数据
- 支持 `100` 并发请求
- 对指定字段执行 `SM4` 加密或掩码脱敏
- 输出顺序正确、结果正确、尽可能快

当前这份记录文档用于说明：

- 现在的程序架构
- 关键性能优化点
- 关键代码位置
- 当前最优压测结果

## 2. 当前整体架构

当前程序采用的是“预加载数据 + 限活跃重任务数 + chunk 内并行 + byte 化输出”的结构。

核心执行链路如下：

```text
HTTP 请求
-> 入队
-> 调度线程发放重任务执行资格
-> heavy job worker 执行单个完整请求
-> chunkExecutor 并行处理 chunk
-> chunk 直接输出 byte[]
-> CsvOutputWriter 顺序写文件
```

### 2.1 请求调度层

关键思路：

- HTTP 请求先进有界队列
- 调度线程只负责控流和投递，不直接做重计算
- 只有拿到 `activeHeavyJobs` 配额的请求，才允许进入完整 `30 万行` 处理流程

关键文件：

- [EncryptService.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/EncryptService.java:1)
- [ExecutorConfig.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/ExecutorConfig.java:1)
- [AppProperties.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/AppProperties.java:1)

当前最优参数：

- `workers = 4`
- `active-heavy-jobs = 3`
- `chunk-size = 5000`
- `queue-capacity = 128`

## 3. 数据加载与内存模型

### 3.1 启动预加载

数据在服务启动时一次性加载到内存，不在请求阶段重复读盘。

关键文件：

- [DatasetLoader.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetLoader.java:1)
- [DatasetSnapshot.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetSnapshot.java:1)

### 3.2 当前列式缓存结构

当前 `DatasetSnapshot` 里保留了三类关键数据：

1. 原始字符串列

- `rawColumns`
- 主要用于 baseline 校验和兼容逻辑

2. 掩码字段的最终输出字节

- `maskedBytes`
- 启动时就完成掩码并转成 UTF-8 `byte[][]`
- 请求阶段直接复用，不再重复编码

3. `SM4` 字段的原始输入字节

- `sm4RawBytes`
- 启动时缓存原始 UTF-8 `byte[][]`
- 请求阶段直接作为加密输入

这样做的好处是：

- 避免请求阶段重复 `String.getBytes()`
- 避免掩码字段重复字符串处理
- 为 `SM4` 路径的 byte 化提供底座

## 4. 当前最关键的性能优化

### 4.1 限活跃重任务数

这是第一层关键优化。

为什么要这么做：

- `100` 并发请求不能真的同时推进 `100` 个完整 `30 万行` 重任务
- 否则会把 `4C8G` 机器直接拖进线程争抢和调度抖动

当前做法：

- 入队可以高并发
- 真正允许进入重计算阶段的请求数严格限制为 `3`

这个策略让吞吐和稳定性达到当前最优平衡。

### 4.2 chunk 内并行

单个请求不会单线程跑完整个文件，而是按 chunk 拆分。

当前做法：

- 每个请求按 `5000` 行拆 chunk
- chunk 交给 `chunkExecutor`
- 最终按顺序收集 `byte[]` 结果并写文件

这样能同时做到：

- 利用多核
- 控制单次内存占用
- 保证输出行顺序

### 4.3 全链路 byte 化

这是当前第二阶段最重要的优化方向。

当前已经做到：

- 掩码字段直接输出缓存的 `byte[]`
- `SM4` 字段直接消费原始 `byte[]`
- chunk 内部直接拼接 `byte[] + ',' + '\n'`
- 文件输出直接写 `byte[]`

这一步把很多原本的：

- `String -> byte[]`
- `StringBuilder -> String`
- `String` 再转 UTF-8

都砍掉了。

## 5. 当前关键代码

### 5.1 调度主链路

- [EncryptService.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/EncryptService.java:1)

重点：

- 请求入队
- dispatcher 线程控流
- `activeHeavyJobSlots` 控制完整重任务并发
- chunk 计算和写盘耗时拆分统计

### 5.2 执行器配置

- [ExecutorConfig.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/ExecutorConfig.java:1)
- [AppProperties.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/config/AppProperties.java:1)
- [application.yml](/D:/code/code/dcc/dcc/src/main/resources/application.yml:1)

重点：

- `chunkExecutor`
- `heavyJobExecutor`
- 公平信号量 `activeHeavyJobSlots`
- 参数化配置，便于比赛环境调参

### 5.3 数据预加载

- [DatasetLoader.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetLoader.java:1)
- [DatasetSnapshot.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/DatasetSnapshot.java:1)

重点：

- CSV 启动预加载
- 掩码字段双缓存：`String[] + byte[][]`
- `SM4` 字段原始字节缓存：`byte[][]`

### 5.4 SM4 路径

- [Sm4Processor.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/Sm4Processor.java:1)

当前关键点：

- `Sm4Session` 在请求内复用
- 复用 `paddedBuffer` 和 `encryptedBuffer`
- 新增 `appendEncryptedHex(...)`
- 不再先构造中间 `hex byte[]`，而是直接把十六进制写进 chunk 缓冲

### 5.5 chunk 输出路径

- [ChunkedExecutor.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkedExecutor.java:1)
- [ChunkBytesBuffer.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/ChunkBytesBuffer.java:1)

当前关键点：

- 按 chunk 直接渲染 `byte[]`
- 掩码字段直接 `append(maskedBytes)`
- `SM4` 字段直接 `appendEncryptedHex(...)`
- 用 `ChunkBytesBuffer` 避免每个字段都新建一份中间十六进制数组

这一步是当前性能提升最明显的关键代码。

### 5.6 输出写盘

- [CsvOutputWriter.java](/D:/code/code/dcc/dcc/src/main/java/com/cmb/dcc/service/CsvOutputWriter.java:1)

当前为了避免 Windows 下 `.tmp -> .csv` 的重命名问题，已经改成：

- 直接写正式文件
- 顺序写 `byte[]`

## 6. 当前性能结论

### 6.1 当前最新稳定结果

最新三轮有效压测报告：

- [load_test_20260517_221152_c100.md](/D:/code/code/dcc/dcc/load-test-reports/param-heavyjobs3/load_test_20260517_221152_c100.md:1)
- [load_test_20260517_221219_c100.md](/D:/code/code/dcc/dcc/load-test-reports/param-heavyjobs3/load_test_20260517_221219_c100.md:1)
- [load_test_20260517_221247_c100.md](/D:/code/code/dcc/dcc/load-test-reports/param-heavyjobs3/load_test_20260517_221247_c100.md:1)

三轮结果：

1. 第 1 轮

- 整轮完成耗时 `4838 ms`
- `P95 = 4582 ms`
- `compute P95 = 217 ms`

2. 第 2 轮

- 整轮完成耗时 `5128 ms`
- `P95 = 4906 ms`
- `compute P95 = 199 ms`

3. 第 3 轮

- 整轮完成耗时 `5021 ms`
- `P95 = 4789 ms`
- `compute P95 = 280 ms`

均值大约为：

- 整轮完成耗时 `4996 ms`
- `P95 = 4759 ms`
- `compute P95 = 232 ms`

### 6.2 相比旧最优版本

旧最优版本：

- 整轮完成耗时 `6406 ms`
- `P95 = 6154 ms`

当前版本：

- 整轮完成耗时均值 `4996 ms`
- `P95` 均值 `4759 ms`

也就是说，当前版本相对旧最优版本：

- 整轮完成时间继续下降约 `22%`
- 同时堆峰值也进一步降低

## 7. 当前结论

当前已经验证清楚的结论有三点：

1. 单纯“全链路 byte 化”还不够

- 如果 `SM4` 后仍然要生成中间 `hex byte[]`
- 只是省内存，不一定更快

2. 真正有效的是“直接把 SM4 十六进制写入 chunk 缓冲”

- 这一步减少了中间数组分配
- 也减少了一次额外拷贝

3. 当前最优实现已经形成

- 限活跃重任务数
- chunk 内并行
- 启动时缓存 `SM4 raw bytes` 和 `mask output bytes`
- `SM4` 直接写 hex 到 chunk buffer
- 文件直接写 `byte[]`

这就是目前仓库里的最佳性能架构。

# 压测脚本说明

## 数据准备

当前仓库内有两类模拟数据：

- 小样例联调数据：`table_data.csv`
- 可批量生成的大数据：使用 `generate_table_data.py`

生成更接近比赛场景的大数据，例如 30 万行：

```bash
python .\scripts\generate_table_data.py --rows 300000 --output .\table_data_large.csv
```

如果只是先做中等规模验证，也可以先生成 5 万或 10 万行：

```bash
python .\scripts\generate_table_data.py --rows 50000 --output .\table_data_50k.csv
python .\scripts\generate_table_data.py --rows 100000 --output .\table_data_100k.csv
```

生成完后，把服务配置中的数据路径改到对应文件即可。

## 1. 使用方式

先启动应用，再在项目根目录执行：

```bash
python .\scripts\load_test.py
```

指定并发数：

```bash
python .\scripts\load_test.py --concurrency 10
python .\scripts\load_test.py --concurrency 50
python .\scripts\load_test.py --concurrency 100
```

指定服务地址或超时时间：

```bash
python .\scripts\load_test.py --base-url "http://127.0.0.1:18084" --timeout-seconds 60
```

指定报告输出目录：

```bash
python .\scripts\load_test.py --report-dir ".\load-test-reports"
```

连续跑多轮：

```bash
python .\scripts\load_test.py --concurrency 10 --rounds 3
```

按多个并发档位依次压测：

```bash
python .\scripts\load_test.py --concurrency-list 10,50,100
```

多个并发档位，每档再跑多轮：

```bash
python .\scripts\load_test.py --concurrency-list 10,50,100 --rounds 2
```

调整运行态采样间隔：

```bash
python .\scripts\load_test.py --concurrency 50 --sample-interval-ms 500
```

## 2. 输出内容

脚本会输出：

- 请求总数、成功数、失败数
- 提交耗时 P50
- 总耗时 P50 / P95 / P99
- 排队、计算、写盘的 P95
- 失败请求明细
- 前 10 条任务结果
- CSV 明细报告
- Markdown 摘要报告

默认会把报告写到项目根目录下的 `load-test-reports` 目录。

当你使用 `--rounds` 或 `--concurrency-list` 跑多轮时，脚本还会额外生成：

- 多轮汇总 CSV
- 多轮汇总 Markdown

同时脚本会在压测过程中抓取：

- `/debug/queue` 中的队列长度、活跃任务数、数据集行数
- `/actuator/prometheus` 中的 `dcc_heap_used_mb`

并输出：

- 运行态采样 CSV
- 报告中的队列峰值、活跃任务峰值、堆内存峰值

## 3. 建议压测顺序

建议先跑：

1. `10` 并发
2. `50` 并发
3. `100` 并发

如果 `100` 并发失败较多，再结合以下接口分析：

- `GET /debug/queue`
- `GET /debug/job/{requestId}`
- `GET /actuator/health`
- `GET /actuator/prometheus`

## 4. 当前脚本定位

这是一版本地联调用的轻量压测脚本，重点是：

- 快速发现请求是否排队严重
- 快速识别失败比例
- 粗看计算和写盘哪个更慢

后续如果需要更强的压测能力，可以继续补：

- 自动抓取 `/debug/queue`
- 结合 `/actuator/prometheus` 生成趋势图
- 自动给出推荐线程数和 chunk 大小

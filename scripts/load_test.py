#!/usr/bin/env python3
# -*- coding: utf-8 -*-

"""
本地压测脚本。

用途：
1. 并发调用 /encrypt 接口。
2. 轮询 /debug/job/{requestId} 获取最终状态。
3. 统计提交耗时、总耗时、排队耗时、计算耗时、写盘耗时。
4. 采样运行态指标，辅助定位瓶颈。

说明：
- 仅使用 Python 标准库，避免额外安装依赖。
- 支持单轮、多轮、多并发档位压测。
- 自动输出 CSV 明细、Markdown 摘要和多轮汇总报告。
"""

from __future__ import annotations

import argparse
import csv
import json
import subprocess
import threading
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import List


FIELD_SETS = [
    # 5 个字段，其中 3 个为 SM4 字段。
    ["user_id", "serial_no", "user_code", "phone", "name"],
    # 5 个字段，其中 4 个为 SM4 字段。
    ["business_key", "device_id", "trans_id", "secret_code", "email"],
    # 6 个字段，其中 3 个为 SM4 字段。
    ["user_id", "business_key", "device_id", "phone", "name", "email"],
    # 6 个字段，其中 4 个为 SM4 字段。
    ["serial_no", "user_code", "trans_id", "secret_code", "id_card", "phone"],
    # 7 个字段，其中 3 个为 SM4 字段。
    ["user_id", "business_key", "secret_code", "id_card", "phone", "name", "email"],
    # 7 个字段，其中 4 个为 SM4 字段。
    ["serial_no", "user_code", "device_id", "trans_id", "id_card", "name", "email"],
]


@dataclass
class LoadTestResult:
    """单个请求的压测结果。"""

    request_id: str
    submit_ok: bool
    submit_ms: float
    state: str
    queue_wait_ms: float
    compute_ms: float
    write_ms: float
    total_ms: float
    output_file: str
    error: str


@dataclass
class RuntimeSample:
    """压测过程中采样到的运行态指标。"""

    timestamp_ms: int
    queue_size: int
    active_jobs: int
    dataset_rows: int
    heap_used_mb: float


@dataclass
class RunSummary:
    """单轮压测汇总结果。"""

    round_no: int
    concurrency: int
    request_count: int
    success_count: int
    failed_count: int
    batch_total_ms: float
    submit_p50: float
    total_p50: float
    total_p95: float
    total_p99: float
    queue_p95: float
    compute_p95: float
    write_p95: float
    peak_queue_size: int
    peak_active_jobs: int
    peak_heap_used_mb: float
    csv_file: str
    runtime_csv_file: str
    markdown_file: str


def parse_args() -> argparse.Namespace:
    """解析命令行参数。"""
    parser = argparse.ArgumentParser(description="DCC 本地压测脚本")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080", help="服务基础地址")
    parser.add_argument("--concurrency", type=int, default=10, help="并发请求数")
    parser.add_argument("--timeout-seconds", type=int, default=30, help="单请求最长等待秒数")
    parser.add_argument("--sm4-key", default="2123433411630000", help="SM4 密钥，必须为 16 字符")
    parser.add_argument("--rounds", type=int, default=1, help="压测轮数，默认 1")
    parser.add_argument(
        "--concurrency-list",
        default="",
        help="并发列表，例如 10,50,100。传入后会忽略 --concurrency，按列表依次压测",
    )
    parser.add_argument(
        "--report-dir",
        default="load-test-reports",
        help="压测结果输出目录，脚本会写入 CSV 明细和 Markdown 摘要",
    )
    parser.add_argument(
        "--sample-interval-ms",
        type=int,
        default=1000,
        help="运行态指标采样间隔，单位毫秒",
    )
    return parser.parse_args()


def build_request(index: int, sm4_key: str) -> dict:
    """构造测试请求体。"""
    fields = FIELD_SETS[index % len(FIELD_SETS)]
    return {
        "requestId": f"REQ_LOAD_{index:04d}",
        "sm4Key": sm4_key,
        "ip": "127.0.0.1",
        "fieldsToEncrypt": fields,
    }


def http_json(method: str, url: str, payload: dict | None = None) -> dict:
    """发送 JSON 请求并解析 JSON 响应。"""
    data = None
    headers = {"Content-Type": "application/json"}
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")

    request = urllib.request.Request(url=url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(request, timeout=10) as response:
        body = response.read().decode("utf-8")
        return json.loads(body)


def http_text(url: str) -> str:
    """发送文本请求。"""
    request = urllib.request.Request(url=url, method="GET")
    with urllib.request.urlopen(request, timeout=10) as response:
        return response.read().decode("utf-8")


def wait_for_status(base_url: str, request_id: str, timeout_seconds: int) -> dict:
    """轮询任务状态，直到成功、失败或超时。"""
    deadline = time.time() + timeout_seconds
    while time.time() < deadline:
        try:
            status = http_json("GET", f"{base_url}/debug/job/{request_id}")
            if status.get("state") in {"SUCCEEDED", "FAILED"}:
                return status
        except Exception:
            # 请求刚入队或服务瞬时繁忙时，允许短暂重试。
            pass
        time.sleep(0.2)
    raise TimeoutError(f"等待任务超时: {request_id}")


def run_one(base_url: str, timeout_seconds: int, request_body: dict) -> LoadTestResult:
    """执行单个压测请求。"""
    request_id = request_body["requestId"]
    submit_ms = 0.0
    try:
        submit_start = time.perf_counter()
        http_json("POST", f"{base_url}/encrypt", request_body)
        submit_ms = (time.perf_counter() - submit_start) * 1000

        status = wait_for_status(base_url, request_id, timeout_seconds)
        return LoadTestResult(
            request_id=request_id,
            submit_ok=True,
            submit_ms=round(submit_ms, 2),
            state=status.get("state", "UNKNOWN"),
            queue_wait_ms=float(status.get("queueWaitMs", 0)),
            compute_ms=float(status.get("computeMs", 0)),
            write_ms=float(status.get("writeMs", 0)),
            total_ms=float(status.get("totalMs", 0)),
            output_file=status.get("outputFile", ""),
            error="",
        )
    except Exception as exc:
        return LoadTestResult(
            request_id=request_id,
            submit_ok=False,
            submit_ms=round(submit_ms, 2),
            state="FAILED",
            queue_wait_ms=0.0,
            compute_ms=0.0,
            write_ms=0.0,
            total_ms=0.0,
            output_file="",
            error=str(exc),
        )


def percentile(values: List[float], pct: float) -> float:
    """计算百分位数。"""
    if not values:
        return 0.0
    ordered = sorted(values)
    index = max(0, min(len(ordered) - 1, int((pct / 100.0) * len(ordered) + 0.999999) - 1))
    return round(ordered[index], 2)


def build_metrics(results: List[LoadTestResult]) -> dict:
    """汇总压测指标，供控制台和报告复用。"""
    success = [item for item in results if item.state == "SUCCEEDED"]
    failed = [item for item in results if item.state != "SUCCEEDED"]

    submit_values = [item.submit_ms for item in results]
    total_values = [item.total_ms for item in success]
    queue_values = [item.queue_wait_ms for item in success]
    compute_values = [item.compute_ms for item in success]
    write_values = [item.write_ms for item in success]

    return {
        "request_count": len(results),
        "success_count": len(success),
        "failed_count": len(failed),
        # 整轮完成耗时等于所有成功请求中最大的 total_ms，可视为最后一个文件写完的时间。
        "batch_total_ms": round(max((item.total_ms for item in success), default=0.0), 2),
        "submit_p50": percentile(submit_values, 50),
        "total_p50": percentile(total_values, 50),
        "total_p95": percentile(total_values, 95),
        "total_p99": percentile(total_values, 99),
        "queue_p95": percentile(queue_values, 95),
        "compute_p95": percentile(compute_values, 95),
        "write_p95": percentile(write_values, 95),
    }


def print_summary(results: List[LoadTestResult], base_url: str, concurrency: int, timeout_seconds: int) -> None:
    """打印压测汇总结果。"""
    metrics = build_metrics(results)
    failed = [item for item in results if item.state != "SUCCEEDED"]

    print(f"开始压测: baseUrl={base_url} concurrency={concurrency} timeout={timeout_seconds}s")
    print()
    print("压测结果摘要")
    print("----------------------------------------")
    print(f"请求总数   : {metrics['request_count']}")
    print(f"成功数     : {metrics['success_count']}")
    print(f"失败数     : {metrics['failed_count']}")
    print(f"整轮完成耗时: {metrics['batch_total_ms']} ms")
    print(f"提交 P50   : {metrics['submit_p50']} ms")
    print(f"总耗时 P50 : {metrics['total_p50']} ms")
    print(f"总耗时 P95 : {metrics['total_p95']} ms")
    print(f"总耗时 P99 : {metrics['total_p99']} ms")
    print(f"排队 P95   : {metrics['queue_p95']} ms")
    print(f"计算 P95   : {metrics['compute_p95']} ms")
    print(f"写盘 P95   : {metrics['write_p95']} ms")

    if failed:
        print()
        print("失败请求明细")
        print("----------------------------------------")
        for item in failed:
            print(f"{item.request_id} | state={item.state} | error={item.error}")

    print()
    print("前 10 条任务结果")
    print("----------------------------------------")
    for item in sorted(results, key=lambda x: x.request_id)[:10]:
        print(
            f"{item.request_id} | {item.state} | submit={item.submit_ms} ms | "
            f"queue={item.queue_wait_ms} ms | compute={item.compute_ms} ms | "
            f"write={item.write_ms} ms | total={item.total_ms} ms"
        )


def parse_prometheus_gauge(metrics_text: str, metric_name: str) -> float:
    """从 Prometheus 文本中提取简单 gauge 值。"""
    prefix = metric_name + " "
    for line in metrics_text.splitlines():
        if line.startswith(prefix):
            try:
                return float(line[len(prefix):].strip())
            except ValueError:
                return 0.0
    return 0.0


def collect_runtime_sample(base_url: str) -> RuntimeSample:
    """采集一次运行态指标。"""
    queue_info = http_json("GET", f"{base_url}/debug/queue")
    prometheus_text = http_text(f"{base_url}/actuator/prometheus")
    return RuntimeSample(
        timestamp_ms=int(time.time() * 1000),
        queue_size=int(queue_info.get("queueSize", 0)),
        active_jobs=int(queue_info.get("activeJobs", 0)),
        dataset_rows=int(queue_info.get("datasetRows", 0)),
        heap_used_mb=parse_prometheus_gauge(prometheus_text, "dcc_heap_used_mb"),
    )


def sample_runtime_metrics(
    base_url: str,
    stop_event: threading.Event,
    sample_interval_ms: int,
    target: List[RuntimeSample],
    lock: threading.Lock,
) -> None:
    """后台定时采样运行态指标。"""
    while not stop_event.is_set():
        try:
            sample = collect_runtime_sample(base_url)
            with lock:
                target.append(sample)
        except Exception:
            # 采样失败不应影响压测主流程，直接忽略本次采样。
            pass
        stop_event.wait(sample_interval_ms / 1000.0)


def parse_concurrency_plan(args: argparse.Namespace) -> List[int]:
    """解析并发执行计划。"""
    if args.concurrency_list.strip():
        values = []
        for part in args.concurrency_list.split(","):
            item = part.strip()
            if not item:
                continue
            value = int(item)
            if value <= 0:
                raise ValueError("并发列表中的值必须大于 0")
            values.append(value)
        if not values:
            raise ValueError("并发列表不能为空")
        return values
    if args.concurrency <= 0:
        raise ValueError("并发数必须大于 0")
    return [args.concurrency]


def write_csv_report(results: List[LoadTestResult], csv_file: Path) -> None:
    """输出逐请求明细 CSV。"""
    csv_file.parent.mkdir(parents=True, exist_ok=True)
    with csv_file.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow([
            "request_id",
            "submit_ok",
            "submit_ms",
            "state",
            "queue_wait_ms",
            "compute_ms",
            "write_ms",
            "total_ms",
            "output_file",
            "error",
        ])
        for item in sorted(results, key=lambda x: x.request_id):
            writer.writerow([
                item.request_id,
                item.submit_ok,
                item.submit_ms,
                item.state,
                item.queue_wait_ms,
                item.compute_ms,
                item.write_ms,
                item.total_ms,
                item.output_file,
                item.error,
            ])


def write_runtime_samples_csv(samples: List[RuntimeSample], csv_file: Path) -> None:
    """输出运行态采样明细。"""
    csv_file.parent.mkdir(parents=True, exist_ok=True)
    with csv_file.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow([
            "timestamp_ms",
            "queue_size",
            "active_jobs",
            "dataset_rows",
            "heap_used_mb",
        ])
        for item in samples:
            writer.writerow([
                item.timestamp_ms,
                item.queue_size,
                item.active_jobs,
                item.dataset_rows,
                item.heap_used_mb,
            ])


def write_markdown_report(
    results: List[LoadTestResult],
    runtime_samples: List[RuntimeSample],
    markdown_file: Path,
    base_url: str,
    concurrency: int,
    timeout_seconds: int,
) -> None:
    """输出 Markdown 摘要报告。"""
    metrics = build_metrics(results)
    failed = [item for item in results if item.state != "SUCCEEDED"]
    peak_queue_size = max((item.queue_size for item in runtime_samples), default=0)
    peak_active_jobs = max((item.active_jobs for item in runtime_samples), default=0)
    peak_heap_used_mb = round(max((item.heap_used_mb for item in runtime_samples), default=0.0), 2)

    markdown_file.parent.mkdir(parents=True, exist_ok=True)
    with markdown_file.open("w", encoding="utf-8") as handle:
        handle.write("# 压测报告\n\n")
        handle.write("## 基本信息\n\n")
        handle.write(f"- 服务地址: `{base_url}`\n")
        handle.write(f"- 并发数: `{concurrency}`\n")
        handle.write(f"- 超时时间: `{timeout_seconds}s`\n")
        handle.write(f"- 生成时间: `{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}`\n\n")

        handle.write("## 摘要指标\n\n")
        handle.write("| 指标 | 数值 |\n")
        handle.write("| --- | --- |\n")
        handle.write(f"| 请求总数 | {metrics['request_count']} |\n")
        handle.write(f"| 成功数 | {metrics['success_count']} |\n")
        handle.write(f"| 失败数 | {metrics['failed_count']} |\n")
        handle.write(f"| 整轮完成耗时 | {metrics['batch_total_ms']} ms |\n")
        handle.write(f"| 提交 P50 | {metrics['submit_p50']} ms |\n")
        handle.write(f"| 总耗时 P50 | {metrics['total_p50']} ms |\n")
        handle.write(f"| 总耗时 P95 | {metrics['total_p95']} ms |\n")
        handle.write(f"| 总耗时 P99 | {metrics['total_p99']} ms |\n")
        handle.write(f"| 排队 P95 | {metrics['queue_p95']} ms |\n")
        handle.write(f"| 计算 P95 | {metrics['compute_p95']} ms |\n")
        handle.write(f"| 写盘 P95 | {metrics['write_p95']} ms |\n\n")

        handle.write("## 运行态指标\n\n")
        handle.write("| 指标 | 数值 |\n")
        handle.write("| --- | --- |\n")
        handle.write(f"| 队列峰值 | {peak_queue_size} |\n")
        handle.write(f"| 活跃任务峰值 | {peak_active_jobs} |\n")
        handle.write(f"| 堆内存峰值 | {peak_heap_used_mb} MB |\n")
        handle.write(f"| 采样点数量 | {len(runtime_samples)} |\n\n")

        handle.write("## 前 10 条任务结果\n\n")
        handle.write("| requestId | state | submitMs | queueWaitMs | computeMs | writeMs | totalMs |\n")
        handle.write("| --- | --- | --- | --- | --- | --- | --- |\n")
        for item in sorted(results, key=lambda x: x.request_id)[:10]:
            handle.write(
                f"| {item.request_id} | {item.state} | {item.submit_ms} | "
                f"{item.queue_wait_ms} | {item.compute_ms} | {item.write_ms} | {item.total_ms} |\n"
            )
        handle.write("\n")

        if failed:
            handle.write("## 失败请求\n\n")
            handle.write("| requestId | state | error |\n")
            handle.write("| --- | --- | --- |\n")
            for item in failed:
                safe_error = item.error.replace("\n", " ").replace("|", "/")
                handle.write(f"| {item.request_id} | {item.state} | {safe_error} |\n")
            handle.write("\n")


def write_reports(
    results: List[LoadTestResult],
    runtime_samples: List[RuntimeSample],
    report_dir: str,
    base_url: str,
    concurrency: int,
    timeout_seconds: int,
) -> tuple[Path, Path, Path]:
    """统一写出 CSV 明细、运行态采样和 Markdown 摘要。"""
    timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    report_root = Path(report_dir)
    csv_file = report_root / f"load_test_{timestamp}_c{concurrency}.csv"
    runtime_csv = report_root / f"load_test_{timestamp}_c{concurrency}_runtime.csv"
    markdown_file = report_root / f"load_test_{timestamp}_c{concurrency}.md"
    write_csv_report(results, csv_file)
    write_runtime_samples_csv(runtime_samples, runtime_csv)
    write_markdown_report(results, runtime_samples, markdown_file, base_url, concurrency, timeout_seconds)
    return csv_file, runtime_csv, markdown_file


def write_experiment_params(
    report_dir: str,
    base_url: str,
    code_branch: str,
    sm4_key: str,
    timeout_seconds: int,
    rounds: int,
    concurrency_plan: List[int],
    sample_interval_ms: int,
    server_config: dict,
) -> Path:
    """在报告目录中写入当前实验参数，避免后续只看报告时忘记配置。"""
    report_root = Path(report_dir)
    report_root.mkdir(parents=True, exist_ok=True)
    params_file = report_root / "experiment-params.md"
    with params_file.open("w", encoding="utf-8") as handle:
        handle.write("# 实验参数记录\n\n")
        handle.write(f"- 生成时间：`{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}`\n")
        handle.write(f"- 服务地址：`{base_url}`\n")
        handle.write(f"- code.branch: `{code_branch}`\n")
        handle.write(f"- 并发计划：`{','.join(str(item) for item in concurrency_plan)}`\n")
        handle.write(f"- 轮数：`{rounds}`\n")
        handle.write(f"- 超时时间：`{timeout_seconds}s`\n")
        handle.write(f"- 采样间隔：`{sample_interval_ms}ms`\n")
        handle.write(f"- SM4 Key：`{sm4_key}`\n")
        handle.write("\n## 服务端配置\n\n")
        if server_config:
            handle.write(f"- dataset.path: `{server_config.get('datasetPath', '')}`\n")
            handle.write(f"- output.directory: `{server_config.get('outputDirectory', '')}`\n")
            handle.write(f"- dataset.rows: `{server_config.get('datasetRows', '')}`\n")
            handle.write(f"- workers: `{server_config.get('configuredWorkers', '')}`\n")
            handle.write(f"- active-heavy-jobs: `{server_config.get('configuredActiveHeavyJobs', '')}`\n")
            handle.write(f"- write-workers: `{server_config.get('configuredWriteWorkers', '')}`\n")
            handle.write(f"- queue-capacity: `{server_config.get('configuredQueueCapacity', '')}`\n")
            handle.write(f"- chunk-size: `{server_config.get('configuredChunkSize', '')}`\n")
            handle.write(f"- write-queue-capacity: `{server_config.get('configuredWriteQueueCapacity', '')}`\n")
            handle.write("\n## 运行时线程池快照\n\n")
            handle.write(f"- heavyJobExecutorPoolSize: `{server_config.get('heavyJobExecutorPoolSize', '')}`\n")
            handle.write(f"- chunkExecutorPoolSize: `{server_config.get('chunkExecutorPoolSize', '')}`\n")
            handle.write(f"- writeExecutorPoolSize: `{server_config.get('writeExecutorPoolSize', '')}`\n")
        else:
            handle.write("- 未获取到 `/debug/queue` 配置快照。\n")
    return params_file


def write_summary_csv(summaries: List[RunSummary], csv_file: Path) -> None:
    """输出多轮压测的汇总 CSV。"""
    csv_file.parent.mkdir(parents=True, exist_ok=True)
    with csv_file.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow([
            "round_no",
            "concurrency",
            "request_count",
            "success_count",
            "failed_count",
            "batch_total_ms",
            "submit_p50",
            "total_p50",
            "total_p95",
            "total_p99",
            "queue_p95",
            "compute_p95",
            "write_p95",
            "peak_queue_size",
            "peak_active_jobs",
            "peak_heap_used_mb",
            "csv_file",
            "runtime_csv_file",
            "markdown_file",
        ])
        for item in summaries:
            writer.writerow([
                item.round_no,
                item.concurrency,
                item.request_count,
                item.success_count,
                item.failed_count,
                item.batch_total_ms,
                item.submit_p50,
                item.total_p50,
                item.total_p95,
                item.total_p99,
                item.queue_p95,
                item.compute_p95,
                item.write_p95,
                item.peak_queue_size,
                item.peak_active_jobs,
                item.peak_heap_used_mb,
                item.csv_file,
                item.runtime_csv_file,
                item.markdown_file,
            ])


def write_summary_markdown(
    summaries: List[RunSummary],
    markdown_file: Path,
    base_url: str,
    timeout_seconds: int,
    rounds: int,
    concurrency_plan: List[int],
) -> None:
    """输出多轮压测汇总 Markdown。"""
    markdown_file.parent.mkdir(parents=True, exist_ok=True)
    with markdown_file.open("w", encoding="utf-8") as handle:
        handle.write("# 多轮压测汇总报告\n\n")
        handle.write("## 基本信息\n\n")
        handle.write(f"- 服务地址: `{base_url}`\n")
        handle.write(f"- 超时时间: `{timeout_seconds}s`\n")
        handle.write(f"- 压测轮数: `{rounds}`\n")
        handle.write(f"- 并发计划: `{','.join(str(item) for item in concurrency_plan)}`\n")
        handle.write(f"- 生成时间: `{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}`\n\n")

        handle.write("## 汇总结果\n\n")
        handle.write("| round | concurrency | requests | success | failed | batchTotalMs | totalP50 | totalP95 | totalP99 | queueP95 | computeP95 | writeP95 | peakQueue | peakActive | peakHeapMB |\n")
        handle.write("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n")
        for item in summaries:
            handle.write(
                f"| {item.round_no} | {item.concurrency} | {item.request_count} | {item.success_count} | "
                f"{item.failed_count} | {item.batch_total_ms} | {item.total_p50} | {item.total_p95} | {item.total_p99} | "
                f"{item.queue_p95} | {item.compute_p95} | {item.write_p95} | "
                f"{item.peak_queue_size} | {item.peak_active_jobs} | {item.peak_heap_used_mb} |\n"
            )

        handle.write("\n## 报告文件\n\n")
        handle.write("| round | concurrency | csv | runtimeCsv | markdown |\n")
        handle.write("| --- | --- | --- | --- | --- |\n")
        for item in summaries:
            handle.write(
                f"| {item.round_no} | {item.concurrency} | `{item.csv_file}` | `{item.runtime_csv_file}` | `{item.markdown_file}` |\n"
            )


def run_round(
    base_url: str,
    concurrency: int,
    timeout_seconds: int,
    sm4_key: str,
    sample_interval_ms: int,
) -> tuple[List[LoadTestResult], List[RuntimeSample]]:
    """执行单轮压测。"""
    requests = [build_request(index, sm4_key) for index in range(1, concurrency + 1)]
    results: List[LoadTestResult] = []
    runtime_samples: List[RuntimeSample] = []
    lock = threading.Lock()
    sample_lock = threading.Lock()
    stop_event = threading.Event()
    sampler = threading.Thread(
        target=sample_runtime_metrics,
        args=(base_url, stop_event, sample_interval_ms, runtime_samples, sample_lock),
        daemon=True,
    )
    sampler.start()

    try:
        # 线程池只用于并发压测客户端，不影响服务端的并发设计。
        with ThreadPoolExecutor(max_workers=concurrency) as executor:
            futures = [
                executor.submit(run_one, base_url, timeout_seconds, request_body)
                for request_body in requests
            ]
            for future in as_completed(futures):
                result = future.result()
                with lock:
                    results.append(result)
    finally:
        stop_event.set()
        sampler.join(timeout=2)

    with sample_lock:
        collected_samples = list(runtime_samples)
    return results, collected_samples


def detect_git_branch() -> str:
    """读取当前代码分支名，失败时保持参数记录可生成。"""
    try:
        completed = subprocess.run(
            ["git", "branch", "--show-current"],
            cwd=Path(__file__).resolve().parents[1],
            check=False,
            capture_output=True,
            text=True,
            timeout=5,
        )
        branch = completed.stdout.strip()
        return branch if branch else "unknown"
    except Exception:
        return "unknown"


def main() -> int:
    """脚本主入口。"""
    args = parse_args()
    if len(args.sm4_key) != 16:
        raise ValueError("SM4 密钥必须为 16 字符")
    if args.rounds <= 0:
        raise ValueError("压测轮数必须大于 0")
    if args.sample_interval_ms <= 0:
        raise ValueError("采样间隔必须大于 0")

    base_url = args.base_url.rstrip("/")
    concurrency_plan = parse_concurrency_plan(args)
    try:
        server_config = http_json("GET", f"{base_url}/debug/queue")
    except Exception:
        server_config = {}
    params_file = write_experiment_params(
        args.report_dir,
        base_url,
        detect_git_branch(),
        args.sm4_key,
        args.timeout_seconds,
        args.rounds,
        concurrency_plan,
        args.sample_interval_ms,
        server_config,
    )
    summaries: List[RunSummary] = []
    all_succeeded = True

    round_no = 0
    for concurrency in concurrency_plan:
        for _ in range(args.rounds):
            round_no += 1
            print()
            print(f"========== 第 {round_no} 轮压测开始，并发={concurrency} ==========")
            results, runtime_samples = run_round(
                base_url,
                concurrency,
                args.timeout_seconds,
                args.sm4_key,
                args.sample_interval_ms,
            )
            print_summary(results, base_url, concurrency, args.timeout_seconds)

            peak_queue_size = max((item.queue_size for item in runtime_samples), default=0)
            peak_active_jobs = max((item.active_jobs for item in runtime_samples), default=0)
            peak_heap_used_mb = round(max((item.heap_used_mb for item in runtime_samples), default=0.0), 2)
            print()
            print("运行态指标")
            print("----------------------------------------")
            print(f"队列峰值     : {peak_queue_size}")
            print(f"活跃任务峰值 : {peak_active_jobs}")
            print(f"堆内存峰值   : {peak_heap_used_mb} MB")
            print(f"采样点数量   : {len(runtime_samples)}")

            csv_file, runtime_csv, markdown_file = write_reports(
                results,
                runtime_samples,
                args.report_dir,
                base_url,
                concurrency,
                args.timeout_seconds,
            )
            metrics = build_metrics(results)
            summaries.append(RunSummary(
                round_no=round_no,
                concurrency=concurrency,
                request_count=metrics["request_count"],
                success_count=metrics["success_count"],
                failed_count=metrics["failed_count"],
                batch_total_ms=metrics["batch_total_ms"],
                submit_p50=metrics["submit_p50"],
                total_p50=metrics["total_p50"],
                total_p95=metrics["total_p95"],
                total_p99=metrics["total_p99"],
                queue_p95=metrics["queue_p95"],
                compute_p95=metrics["compute_p95"],
                write_p95=metrics["write_p95"],
                peak_queue_size=peak_queue_size,
                peak_active_jobs=peak_active_jobs,
                peak_heap_used_mb=peak_heap_used_mb,
                csv_file=str(csv_file),
                runtime_csv_file=str(runtime_csv),
                markdown_file=str(markdown_file),
            ))
            print()
            print("报告文件")
            print("----------------------------------------")
            print(f"CSV 明细 : {csv_file}")
            print(f"运行态   : {runtime_csv}")
            print(f"Markdown : {markdown_file}")
            print(f"参数记录 : {params_file}")
            all_succeeded = all_succeeded and all(item.state == "SUCCEEDED" for item in results)

    if len(summaries) > 1:
        timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
        summary_root = Path(args.report_dir)
        summary_csv = summary_root / f"load_test_summary_{timestamp}.csv"
        summary_md = summary_root / f"load_test_summary_{timestamp}.md"
        write_summary_csv(summaries, summary_csv)
        write_summary_markdown(
            summaries,
            summary_md,
            base_url,
            args.timeout_seconds,
            args.rounds,
            concurrency_plan,
        )
        print()
        print("多轮汇总报告")
        print("----------------------------------------")
        print(f"Summary CSV : {summary_csv}")
        print(f"Summary MD  : {summary_md}")

    return 0 if all_succeeded else 1


if __name__ == "__main__":
    raise SystemExit(main())

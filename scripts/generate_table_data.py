#!/usr/bin/env python3
# -*- coding: utf-8 -*-

"""
生成比赛风格的模拟 CSV 数据。

设计目标：
1. 字段结构与题目一致。
2. 支持生成较大规模数据，便于压测。
3. 只使用标准库，避免额外依赖。
4. 输出 UTF-8 CSV，带表头，方便本地联调。
"""

from __future__ import annotations

import argparse
import csv
import random
from pathlib import Path


HEADERS = [
    "user_id",
    "serial_no",
    "user_code",
    "business_key",
    "id_card",
    "phone",
    "name",
    "email",
    "device_id",
    "trans_id",
    "secret_code",
]

SURNAMES = list("赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜")
GIVEN_NAMES = [
    "一诺", "子涵", "宇辰", "雨桐", "梓轩", "浩然", "欣怡", "晨曦", "佳宁", "嘉豪",
    "思远", "明轩", "可心", "书瑶", "慕晴", "天佑", "浩宇", "佳琪", "若溪", "安然",
]
EMAIL_DOMAINS = [
    "example.com", "demo.net", "sample.org", "mail.cn", "corp.com", "service.io",
]
USER_CODES = [
    "ACSE", "BCDF", "CMBD", "DATA", "USER", "INFO", "TEST", "CORE", "SAFE", "LINK",
    "FAST", "WIND", "FLOW", "EDGE", "NODE", "PIPE", "GRID", "MESH", "AUTH", "COMP",
]


def parse_args() -> argparse.Namespace:
    """解析命令行参数。"""
    parser = argparse.ArgumentParser(description="生成比赛风格模拟数据")
    parser.add_argument("--rows", type=int, default=300000, help="生成数据行数，默认 300000")
    parser.add_argument(
        "--output",
        default="table_data_large.csv",
        help="输出文件路径，默认 table_data_large.csv",
    )
    parser.add_argument("--seed", type=int, default=20260516, help="随机种子，默认固定值便于复现")
    return parser.parse_args()


def random_user_code(index: int) -> str:
    """生成 4 位用户编码。"""
    return USER_CODES[index % len(USER_CODES)]


def random_business_key(rng: random.Random) -> str:
    """生成 8 到 16 位业务密钥，混合字母、数字和特殊字符。"""
    alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789@#$%_-!*"
    length = rng.randint(8, 16)
    return "".join(rng.choice(alphabet) for _ in range(length))


def random_id_card(rng: random.Random, index: int) -> str:
    """生成 18 位身份证风格字符串。"""
    region = rng.choice(["110101", "310101", "440524", "510107", "320311", "420106", "610104", "330105"])
    year = 1970 + (index % 35)
    month = rng.randint(1, 12)
    day = rng.randint(1, 28)
    seq = rng.randint(100, 999)
    suffix = rng.choice("0123456789X")
    return f"{region}{year:04d}{month:02d}{day:02d}{seq}{suffix}"


def random_phone(index: int) -> str:
    """生成 11 位手机号。"""
    prefix = ["131", "132", "133", "135", "136", "137", "138", "139", "151", "152", "155", "156", "157", "158", "159", "186", "187", "188"]
    head = prefix[index % len(prefix)]
    tail = 10000000 + (index % 89999999)
    return f"{head}{tail:08d}"


def random_name(rng: random.Random, index: int) -> str:
    """生成中文姓名。"""
    surname = SURNAMES[index % len(SURNAMES)]
    given = GIVEN_NAMES[rng.randint(0, len(GIVEN_NAMES) - 1)]
    return surname + given


def random_email(name: str, rng: random.Random, index: int) -> str:
    """生成邮箱地址。"""
    local = f"user{index}_{rng.randint(100, 999)}"
    domain = EMAIL_DOMAINS[index % len(EMAIL_DOMAINS)]
    return f"{local}@{domain}"


def random_device_id(rng: random.Random) -> str:
    """生成 MAC 风格设备编号。"""
    parts = [f"{rng.randint(0, 255):02X}" for _ in range(6)]
    return ":".join(parts)


def random_secret_code(rng: random.Random) -> str:
    """生成 6 位数字字母混合验证码。"""
    alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    return "".join(rng.choice(alphabet) for _ in range(6))


def build_row(index: int, rng: random.Random) -> list[str]:
    """构造单行数据。"""
    user_id = f"{10000 + (index % 90000):05d}"
    serial_no = f"{1219879811300 + index:013d}"
    user_code = random_user_code(index)
    business_key = random_business_key(rng)
    id_card = random_id_card(rng, index)
    phone = random_phone(index)
    name = random_name(rng, index)
    email = random_email(name, rng, index)
    device_id = random_device_id(rng)
    trans_id = f"{198726301971241760 + index:018d}"
    secret_code = random_secret_code(rng)
    return [
        user_id,
        serial_no,
        user_code,
        business_key,
        id_card,
        phone,
        name,
        email,
        device_id,
        trans_id,
        secret_code,
    ]


def main() -> int:
    """脚本主入口。"""
    args = parse_args()
    if args.rows <= 0:
        raise ValueError("rows 必须大于 0")

    rng = random.Random(args.seed)
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)

    with output.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(HEADERS)
        # 按行流式写出，避免生成大数据时一次性占用过多内存。
        for index in range(1, args.rows + 1):
            writer.writerow(build_row(index, rng))
            if index % 50000 == 0:
                print(f"已生成 {index} 行 -> {output}")

    print(f"生成完成: rows={args.rows}, output={output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

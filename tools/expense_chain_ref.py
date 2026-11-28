#!/usr/bin/env python3
"""CoNest 账单版本链的参考实现（规范的可执行定义）。

用途：
1. 后端 / 前端实现哈希链时，以本文件的规范化为准绳（`canonical` + `commit_hash`）。
2. 生成测试向量：`python tools/expense_chain_ref.py`。
3. 校验一条链是否自洽：`python tools/expense_chain_ref.py --verify chain.json`。

规范（与 docs/expense-versions.md 一致）：
- 规范化 JSON：键按 Unicode 码点升序，分隔符 "," 与 ":"，无多余空白，非 ASCII 字符保留原字符（UTF-8）。
- 数字一律为整数（金额单位「分」），不出现浮点 / 科学计数 / NaN。
- 哈希输入：commit 去掉 `hash` 字段（保留 `prevHash`）后的规范化 JSON，UTF-8 字节。
- 哈希输出："sha256:" + 小写十六进制。
"""

from __future__ import annotations

import hashlib
import json
import sys

GENESIS_PREV = "sha256:" + "0" * 64


def canonical(obj: object) -> str:
    """按键排序、无多余空白的规范化 JSON。"""
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"), sort_keys=True)


def commit_hash(commit_without_hash: dict) -> str:
    return "sha256:" + hashlib.sha256(canonical(commit_without_hash).encode("utf-8")).hexdigest()


def seal(body: dict, prev_hash: str) -> dict:
    """给 commit 补上 prevHash 与 hash 两个字段。"""
    sealed = dict(body)
    sealed["prevHash"] = prev_hash
    sealed["hash"] = commit_hash(sealed)
    return sealed


def verify(chain: list[dict]) -> tuple[bool, int | None]:
    """按 version 升序校验整条链，返回 (是否自洽, 第一个断点 version)。"""
    prev = GENESIS_PREV
    for expected_version, commit in enumerate(sorted(chain, key=lambda c: c["version"]), start=1):
        body = {k: v for k, v in commit.items() if k != "hash"}
        if body.get("prevHash") != prev:
            return False, expected_version
        if commit.get("hash") != commit_hash(body):
            return False, expected_version
        prev = commit["hash"]
    return True, None


def demo_chain() -> list[dict]:
    """文档里用到的那条示例链：新增 → 改金额和说明 → 只改说明。"""
    v1 = seal(
        {
            "expenseId": "exp_001",
            "version": 1,
            "authorId": "u_mock_001",
            "createdAt": "2026-11-28T12:31:00+08:00",
            "change": {
                "op": "create",
                "fields": ["amountMinor", "currency", "note", "occurredAt", "payerId"],
            },
            "snapshot": {
                "amountMinor": 3200,
                "currency": "CNY",
                "note": "外卖",
                "occurredAt": "2026-11-28T12:30:00+08:00",
                "payerId": "u_mock_001",
            },
        },
        GENESIS_PREV,
    )
    v2 = seal(
        {
            "expenseId": "exp_001",
            "version": 2,
            "authorId": "u_mock_001",
            "createdAt": "2026-11-28T15:02:00+08:00",
            "change": {"op": "edit", "fields": ["amountMinor", "note"]},
            "snapshot": {
                "amountMinor": 3500,
                "currency": "CNY",
                "note": "外卖（加饮料）",
                "occurredAt": "2026-11-28T12:30:00+08:00",
                "payerId": "u_mock_001",
            },
        },
        v1["hash"],
    )
    v3 = seal(
        {
            "expenseId": "exp_001",
            "version": 3,
            "authorId": "u_mock_002",
            "createdAt": "2026-11-28T18:40:00+08:00",
            "change": {"op": "edit", "fields": ["note"]},
            "snapshot": {
                "amountMinor": 3500,
                "currency": "CNY",
                "note": "外卖（加饮料，室友分摊）",
                "occurredAt": "2026-11-28T12:30:00+08:00",
                "payerId": "u_mock_001",
            },
        },
        v2["hash"],
    )
    return [v1, v2, v3]


def main(argv: list[str]) -> int:
    if len(argv) >= 3 and argv[1] == "--verify":
        with open(argv[2], encoding="utf-8") as fh:
            chain = json.load(fh)
        ok, broken = verify(chain)
        print(json.dumps({"valid": ok, "brokenAtVersion": broken}, ensure_ascii=False))
        return 0 if ok else 1

    chain = demo_chain()
    ok, broken = verify(chain)
    print(json.dumps(chain, ensure_ascii=False, indent=2))
    print()
    print("canonical v1 (hash input):", canonical({k: v for k, v in chain[0].items() if k != "hash"}))
    print("self-check:", {"valid": ok, "brokenAtVersion": broken})
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))

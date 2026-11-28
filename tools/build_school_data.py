#!/usr/bin/env python3
"""生成 CoNest 的离线学校名单（assets/universities.json + assets/schools_middle.json）。

数据来源（可复现）：
- 高校：https://github.com/fjw345/Universities-in-China-Mainland
  `china_mainland_universities.json`（教育部全国高校名单，按省分组，含 985/211/双一流/本科 等标签）
- 中学宽表：https://github.com/DaoSword/China-Education-Data
  `数据收集-中等教育/04-数据宽表/中等教育数据宽表-中学.csv`（14855 条，带省/市/区）
- 中学 POI：https://github.com/baisheng/The-Location-Data-of-Schools-in-China
  `学校-28610-只有省市区.json`（28610 条学校 POI，筛出名称含"中学/高中/初中/附中"的）

清洗规则：
- 中学 POI 过滤掉小学/幼儿园/大学/学院/职业/技工/技校/中专/大专/培训/辅导；
- 按学校名称去重（宽表优先，POI 只补宽表没有的校名）；
- `initial` = 校名首字的拼音首字母（pypinyin），非汉字的字母取大写，其余记 `#`。

用法：
    python tools/build_school_data.py            # 有缓存就不重复下载
    python tools/build_school_data.py --refresh  # 强制重新下载

依赖：pypinyin（pip install pypinyin）
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import os
import sys
import urllib.parse
import urllib.request

from pypinyin import lazy_pinyin

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "build", "school-data")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")

UNIVERSITY_URL = (
    "https://raw.githubusercontent.com/fjw345/Universities-in-China-Mainland/master/"
    "china_mainland_universities.json"
)
MIDDLE_CSV_URL = (
    "https://raw.githubusercontent.com/DaoSword/China-Education-Data/main/"
    + urllib.parse.quote("数据收集-中等教育/04-数据宽表/中等教育数据宽表-中学.csv")
)
POI_URL = (
    "https://raw.githubusercontent.com/baisheng/The-Location-Data-of-Schools-in-China/master/"
    + urllib.parse.quote("学校-28610-只有省市区.json")
)

# 高校 tags 里这些不是城市名
UNIVERSITY_TAG_WORDS = {
    "C9", "985", "211", "双一流", "本科", "专科", "高职", "职业", "民办",
    "中外合作办学", "内地与港澳台地区合作办学", "军事", "强基计划",
}

MIDDLE_KEYWORDS = ("中学", "高中", "初中", "附中", "一贯制", "完全中学")
MIDDLE_BLOCKLIST = (
    "小学", "幼儿园", "大学", "学院", "职业", "技工", "技校", "中专", "大专",
    "培训", "辅导", "教育集团", "专修",
)


def download(url: str, path: str, refresh: bool) -> str:
    if os.path.exists(path) and not refresh:
        return path
    os.makedirs(os.path.dirname(path), exist_ok=True)
    print(f"下载 {url}")
    req = urllib.request.Request(url, headers={"User-Agent": "conest-data"})
    with urllib.request.urlopen(req, timeout=120) as resp, open(path, "wb") as fh:
        fh.write(resp.read())
    print(f"  -> {path} ({os.path.getsize(path)} bytes)")
    return path


def initial_of(name: str) -> str:
    """校名首字的拼音首字母；无法判断时归到 #。"""
    name = name.strip()
    if not name:
        return "#"
    first = name[0]
    if first.isascii() and first.isalpha():
        return first.upper()
    if "\u4e00" <= first <= "\u9fff":
        letters = lazy_pinyin(first, errors=lambda chars: [""])
        head = letters[0][:1].upper() if letters and letters[0] else ""
        return head if head.isalpha() else "#"
    return "#"


def load_universities(path: str) -> list[dict]:
    with open(path, encoding="utf-8") as fh:
        raw = json.load(fh)

    items: dict[str, dict] = {}
    for province, groups in raw.items():
        for group in (groups or {}).values():
            for entry in group or []:
                name = (entry.get("name") or "").strip()
                if not name:
                    continue
                tags = entry.get("tags") or []
                city = next(
                    (t for t in reversed(tags) if t and t not in UNIVERSITY_TAG_WORDS),
                    province,
                )
                items.setdefault(
                    name,
                    {
                        "name": name,
                        "province": province,
                        "city": city,
                        "initial": initial_of(name),
                    },
                )
    return sorted(items.values(), key=lambda s: (s["initial"] == "#", s["initial"], lazy_pinyin(s["name"])))


def load_middle_schools(csv_path: str, poi_path: str) -> list[dict]:
    items: dict[str, dict] = {}

    with open(csv_path, encoding="utf-8-sig", newline="") as fh:
        for row in csv.DictReader(fh):
            name = (row.get("学校名称") or "").strip()
            if not name or name in items:
                continue
            items[name] = {
                "name": name,
                "province": (row.get("省级位置") or "").strip(),
                "city": (row.get("地级位置") or "").strip(),
                "initial": initial_of(name),
            }

    wide_count = len(items)

    with open(poi_path, encoding="utf-8") as fh:
        poi = json.load(fh)

    added = 0
    for entry in poi:
        name = (entry.get("name") or "").strip()
        if not name or name in items:
            continue
        if not any(k in name for k in MIDDLE_KEYWORDS):
            continue
        if any(k in name for k in MIDDLE_BLOCKLIST):
            continue
        items[name] = {
            "name": name,
            "province": (entry.get("province") or "").strip(),
            "city": (entry.get("city") or "").strip(),
            "initial": initial_of(name),
        }
        added += 1

    print(f"  宽表 {wide_count} 条，POI 补充 {added} 条")
    return sorted(items.values(), key=lambda s: (s["initial"] == "#", s["initial"], lazy_pinyin(s["name"])))


def write_json(path: str, data: list[dict]) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    text = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(text)
    print(f"写出 {path}: {len(data)} 条, {os.path.getsize(path)} bytes")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--refresh", action="store_true", help="强制重新下载原始数据")
    args = parser.parse_args(argv[1:])

    os.makedirs(CACHE, exist_ok=True)
    uni_path = download(UNIVERSITY_URL, os.path.join(CACHE, "university_raw.json"), args.refresh)
    csv_path = download(MIDDLE_CSV_URL, os.path.join(CACHE, "middle_wide.csv"), args.refresh)
    poi_path = download(POI_URL, os.path.join(CACHE, "schools_poi_raw.json"), args.refresh)

    print("生成高校名单…")
    universities = load_universities(uni_path)
    write_json(os.path.join(ASSETS, "universities.json"), universities)

    print("生成中学名单…")
    middle = load_middle_schools(csv_path, poi_path)
    write_json(os.path.join(ASSETS, "schools_middle.json"), middle)

    for label, data in (("高校", universities), ("中学", middle)):
        groups: dict[str, int] = {}
        for item in data:
            groups[item["initial"]] = groups.get(item["initial"], 0) + 1
        top = sorted(groups.items())[:6]
        print(f"{label}分组 {len(groups)} 个，示例 {top}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))

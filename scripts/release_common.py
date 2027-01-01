#!/usr/bin/env python3
"""发布脚本共用的版本条目合并与 JSON 读写工具。"""

import copy
import json
import re
from pathlib import Path
from typing import Any, Dict, List

ROOT = Path(__file__).resolve().parent.parent
VERSION_FILE = ROOT / "update" / "version.json"
HISTORY_FILE = ROOT / "update" / "history.json"
SEMVER_RE = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$")


class ReleaseError(RuntimeError):
    """可直接展示给维护者的发布错误。"""


def parse_version(value: str) -> tuple:
    match = SEMVER_RE.fullmatch(value)
    if not match:
        raise ReleaseError(f"版本号必须是 X.Y.Z（不允许前导零）：{value!r}")
    return tuple(int(part) for part in match.groups())


def load_json(path: Path) -> Dict[str, Any]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise ReleaseError(f"无法读取 JSON：{path}：{exc}") from exc
    if not isinstance(data, dict):
        raise ReleaseError(f"JSON 顶层必须是对象：{path}")
    return data


def write_json(path: Path, data: Dict[str, Any]) -> None:
    text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    path.write_text(text, encoding="utf-8", newline="\n")


def validate_history_document(data: Dict[str, Any]) -> List[Dict[str, Any]]:
    entries = data.get("history")
    if not isinstance(entries, list):
        raise ReleaseError("history.json 缺少 history 数组")
    for entry in entries:
        if not isinstance(entry, dict):
            raise ReleaseError("history.json 的 history 条目必须是对象")
        if not isinstance(entry.get("versionName"), str) or not isinstance(entry.get("versionCode"), int):
            raise ReleaseError("history.json 条目缺少 versionName 或 versionCode")
    return entries


def upsert_history(document: Dict[str, Any], entry: Dict[str, Any], keep: int = 12) -> Dict[str, Any]:
    """按版本名或 versionCode 替换旧条目，按 versionCode 倒序并截到保留条数。"""
    merged = copy.deepcopy(document)
    entries = validate_history_document(merged)
    entries = [item for item in entries
               if item.get("versionName") != entry["versionName"]
               and item.get("versionCode") != entry["versionCode"]]
    entries.append(copy.deepcopy(entry))
    entries.sort(key=lambda item: int(item["versionCode"]), reverse=True)
    merged["history"] = entries[:keep]
    return merged


def merge_histories(base: Dict[str, Any], incoming: Dict[str, Any], keep: int = 12) -> Dict[str, Any]:
    """把 GitHub history 的全部条目并入 Gitee 兼容 history，保留旧平台历史。"""
    merged = copy.deepcopy(base)
    entries = validate_history_document(merged)
    for entry in validate_history_document(incoming):
        entries = [item for item in entries
                   if item.get("versionName") != entry["versionName"]
                   and item.get("versionCode") != entry["versionCode"]]
        entries.append(copy.deepcopy(entry))
    entries.sort(key=lambda item: int(item["versionCode"]), reverse=True)
    merged["history"] = entries[:keep]
    if not merged.get("app"):
        merged["app"] = incoming.get("app", "AccountBook")
    return merged

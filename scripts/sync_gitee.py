#!/usr/bin/env python3
"""把正式版的更新元数据同步到 Gitee master，供旧客户端过渡到 GitHub 下载。

只更新 Gitee 的 update/history.json 与 update/version.json，不改源码，也不向 GitHub
发送任何内容。需要 Gitee 令牌（环境变量 GITEE_TOKEN 或仓库根目录 .gitee_token）。
"""

import argparse
import base64
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, Optional, Tuple

from release_common import (HISTORY_FILE, ROOT, VERSION_FILE, ReleaseError, load_json,
                            merge_histories, validate_history_document)

GITEE_OWNER = "Qinwwww453"
GITEE_REPO = "account-book"
GITEE_BRANCH = "master"
GITEE_API = f"https://gitee.com/api/v5/repos/{GITEE_OWNER}/{GITEE_REPO}"
USER_AGENT = "account-book-release/1.0"


def find_gitee_token() -> str:
    candidates = [os.environ.get("GITEE_TOKEN"), str(ROOT / ".gitee_token"), str(Path.home() / ".gitee_token")]
    for value in candidates:
        if value:
            path = Path(value).expanduser()
            if path.is_file():
                token = path.read_text(encoding="utf-8").strip()
                if token:
                    return token
    raise ReleaseError("缺少 Gitee 令牌：设置 GITEE_TOKEN，或在仓库根目录创建被忽略的 .gitee_token")


def request_json(method: str, url: str, fields: Optional[Dict[str, str]] = None,
                 timeout: int = 60) -> Any:
    headers = {"Accept": "application/json", "User-Agent": USER_AGENT}
    data = None
    if fields is not None:
        # Gitee 的写接口使用表单字段；令牌只放在请求体中，不放进 URL。
        data = urllib.parse.urlencode(fields).encode("utf-8")
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    safe_url = url.split("?", 1)[0]
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:800]
        raise ReleaseError(f"Gitee API {method} {safe_url} 返回 HTTP {exc.code}：{detail}") from None
    except (urllib.error.URLError, OSError) as exc:
        raise ReleaseError(f"无法连接 Gitee API（{method} {safe_url}）：{exc}") from None
    if not raw:
        return {}
    try:
        return json.loads(raw.decode("utf-8"))
    except ValueError as exc:
        raise ReleaseError(f"Gitee API 未返回合法 JSON（{method} {safe_url}）：{exc}") from None


def get_remote_file(path: str) -> Tuple[str, str]:
    encoded_path = urllib.parse.quote(path, safe="/")
    url = f"{GITEE_API}/contents/{encoded_path}?ref={urllib.parse.quote(GITEE_BRANCH)}"
    payload = request_json("GET", url)
    if not isinstance(payload, dict) or not isinstance(payload.get("sha"), str):
        raise ReleaseError(f"Gitee 返回的 {path} 缺少文件 sha")
    content = payload.get("content")
    if not isinstance(content, str):
        raise ReleaseError(f"Gitee 返回的 {path} 缺少文件内容")
    try:
        text = base64.b64decode(content).decode("utf-8")
    except (ValueError, UnicodeDecodeError) as exc:
        raise ReleaseError(f"无法解码 Gitee 的 {path}：{exc}") from None
    return payload["sha"], text


def put_remote_file(token: str, path: str, sha: str, text: str, message: str) -> None:
    encoded_path = urllib.parse.quote(path, safe="/")
    url = f"{GITEE_API}/contents/{encoded_path}"
    payload = request_json("PUT", url, {
        "access_token": token,
        "content": base64.b64encode(text.encode("utf-8")).decode("ascii"),
        "sha": sha,
        "message": message,
        "branch": GITEE_BRANCH,
    }, timeout=180)
    if isinstance(payload, dict) and isinstance(payload.get("sha"), str):
        return
    # 实测 PUT 已落库时也可能不返回 sha；回读内容一致即可确认成功。
    for attempt in range(3):
        _, saved_text = get_remote_file(path)
        if saved_text == text:
            return
        if attempt < 2:
            time.sleep(2)
    raise ReleaseError(f"Gitee 更新 {path} 后无法从远端确认新内容，请登录 Gitee 核对远端状态")


def read_remote_text(path: str) -> Tuple[str, Dict[str, Any]]:
    sha, text = get_remote_file(path)
    try:
        data = json.loads(text)
    except ValueError as exc:
        raise ReleaseError(f"Gitee 的 {path} 不是合法 JSON：{exc}") from None
    if not isinstance(data, dict):
        raise ReleaseError(f"Gitee 的 {path} 顶层必须是对象")
    return sha, data


def sync_gitee(version_data: Dict[str, Any], history_data: Dict[str, Any], token: str,
               log=print) -> bool:
    """先写合并历史，再切换 version.json。返回是否发生了写入。"""
    validate_history_document(history_data)
    for field in ("versionCode", "versionName", "urls", "sha256", "size", "changelog"):
        if field not in version_data:
            raise ReleaseError(f"本地 version.json 缺少字段：{field}")
    latest = max(history_data["history"], key=lambda entry: entry["versionCode"], default=None)
    if latest is None or (version_data["versionCode"], version_data["versionName"]) != (
            latest["versionCode"], latest["versionName"]):
        raise ReleaseError("本地 version.json 必须与 history 中 versionCode 最大的版本一致")

    history_sha, remote_history = read_remote_text("update/history.json")
    version_sha, remote_version = read_remote_text("update/version.json")
    merged_history = merge_histories(remote_history, history_data)
    changed = False
    if merged_history != remote_history:
        text = json.dumps(merged_history, ensure_ascii=False, indent=2) + "\n"
        put_remote_file(token, "update/history.json", history_sha, text,
                        f"chore：同步 {version_data['versionName']} 更新历史")
        log("Gitee：已合并更新历史")
        changed = True
    else:
        log("Gitee：更新历史已是最新")
    if remote_version != version_data:
        text = json.dumps(version_data, ensure_ascii=False, indent=2) + "\n"
        # version.json 放在最后写入，旧客户端从这一刻起才会看到新版本。
        put_remote_file(token, "update/version.json", version_sha, text,
                        f"chore：发布 {version_data['versionName']} 更新元数据")
        log(f"Gitee：已切换到 {version_data['versionName']} (versionCode {version_data['versionCode']})")
        changed = True
    else:
        log("Gitee：version.json 已是最新")
    return changed


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="同步 Gitee 兼容更新元数据（不修改源码）")
    parser.add_argument("--check", action="store_true", help="只读检查，不写入 Gitee")
    args = parser.parse_args(argv)
    try:
        version_data = load_json(VERSION_FILE)
        history_data = load_json(HISTORY_FILE)
        if args.check:
            _, remote_history = read_remote_text("update/history.json")
            _, remote_version = read_remote_text("update/version.json")
            history_ok = merge_histories(remote_history, history_data) == remote_history
            version_ok = remote_version == version_data
            print(f"Gitee history 已同步：{history_ok}；version 已同步：{version_ok}")
            return 0 if history_ok and version_ok else 1
        changed = sync_gitee(version_data, history_data, find_gitee_token())
        print("Gitee 元数据同步完成" if changed else "Gitee 元数据无需更改")
        return 0
    except ReleaseError as exc:
        print(f"错误：{exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

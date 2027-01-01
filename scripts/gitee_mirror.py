#!/usr/bin/env python3
"""把已校验的正式版 APK 同步到 Gitee Release，作为国内下载镜像。

镜像使用独立标签 gh-vX.Y.Z，附件名与 GitHub 相同；不改 Gitee 源码，也不创建旧客户端
使用的 vX.Y.Z 标签（旧仓库已占用部分历史版本标签）。重复运行会先校验已有资产，不重复上传。
用法：python scripts/gitee_mirror.py X.Y.Z
"""

import argparse
import hashlib
import json
import secrets
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Dict, Optional

from release_common import ROOT, VERSION_FILE, ReleaseError, load_json, parse_version
from sync_gitee import (GITEE_API, GITEE_BRANCH, GITEE_OWNER, GITEE_REPO, USER_AGENT,
                        find_gitee_token, request_json)

MIRROR_TAG_PREFIX = "gh-v"
GITHUB_RELEASES_URL = f"https://github.com/WWWWq111/{GITEE_REPO}/releases/tag"


def mirror_tag(version: str) -> str:
    parse_version(version)
    return f"{MIRROR_TAG_PREFIX}{version}"


def mirror_url(version: str) -> str:
    tag = mirror_tag(version)
    return f"https://gitee.com/{GITEE_OWNER}/{GITEE_REPO}/releases/download/{tag}/account-book-v{version}.apk"


def find_mirror_release(version: str) -> Optional[Dict[str, Any]]:
    tag = mirror_tag(version)
    payload = request_json("GET", f"{GITEE_API}/releases?per_page=100", timeout=180)
    if not isinstance(payload, list):
        raise ReleaseError("Gitee Releases 列表响应格式异常")
    matches = [item for item in payload if isinstance(item, dict) and item.get("tag_name") == tag]
    if len(matches) > 1:
        raise ReleaseError(f"Gitee 存在多个标签为 {tag} 的 Release，请先人工核对")
    return matches[0] if matches else None


def _asset(release: Dict[str, Any], asset_name: str) -> Optional[Dict[str, Any]]:
    for item in release.get("assets") or []:
        if isinstance(item, dict) and item.get("name") == asset_name:
            return item
    return None


def _create_release(token: str, version: str, notes: str) -> Dict[str, Any]:
    tag = mirror_tag(version)
    body = (f"{notes}\n\n---\n本条目是国内下载镜像，APK 与 "
            f"[GitHub Release v{version}]({GITHUB_RELEASES_URL}/v{version}) 完全一致。")
    fields = {
        "access_token": token,
        "tag_name": tag,
        "target_commitish": GITEE_BRANCH,
        "name": f"account-book v{version}（国内镜像）",
        "body": body,
        "prerelease": "false",
    }
    try:
        result = request_json("POST", f"{GITEE_API}/releases", fields, timeout=240)
    except ReleaseError:
        # 写请求可能已成功但响应超时；先按独立镜像标签回查，避免重复创建。
        time.sleep(3)
        existing = find_mirror_release(version)
        if existing is not None:
            return existing
        raise
    if not isinstance(result, dict) or not isinstance(result.get("id"), int):
        raise ReleaseError("Gitee 未返回新镜像 Release 的 id")
    return result


def _upload_asset(token: str, release_id: int, asset_name: str, artifact: Path) -> None:
    boundary = "----accountbook" + secrets.token_hex(16)
    prefix = (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"access_token\"\r\n\r\n"
        f"{token}\r\n"
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{asset_name}\"\r\n"
        "Content-Type: application/vnd.android.package-archive\r\n\r\n"
    ).encode("utf-8")
    suffix = f"\r\n--{boundary}--\r\n".encode("ascii")
    body = prefix + artifact.read_bytes() + suffix
    url = f"{GITEE_API}/releases/{release_id}/attach_files"
    request = urllib.request.Request(url, data=body, method="POST", headers={
        "Accept": "application/json",
        "Content-Type": f"multipart/form-data; boundary={boundary}",
        "Content-Length": str(len(body)),
        "User-Agent": USER_AGENT,
    })
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            response.read()
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:800]
        raise ReleaseError(f"Gitee 上传附件返回 HTTP {exc.code}：{detail}") from None
    except (urllib.error.URLError, OSError) as exc:
        raise ReleaseError(f"无法上传 Gitee 镜像附件：{exc}") from None


def _wait_for_asset(version: str, asset_name: str, attempts: int = 5) -> Optional[Dict[str, Any]]:
    for attempt in range(attempts):
        release = find_mirror_release(version)
        if release is not None:
            asset = _asset(release, asset_name)
            if asset is not None:
                return asset
        if attempt + 1 < attempts:
            time.sleep(2)
    return None


def _download_digest(url: str, timeout: int = 180) -> tuple:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    digest = hashlib.sha256()
    size = 0
    with urllib.request.urlopen(request, timeout=timeout) as response:
        while True:
            chunk = response.read(64 * 1024)
            if not chunk:
                break
            digest.update(chunk)
            size += len(chunk)
    return size, digest.hexdigest()


def _verify_download(url: str, size: int, sha256: str) -> None:
    last_error: Optional[Exception] = None
    for attempt in range(3):
        try:
            actual_size, actual_sha256 = _download_digest(url)
            if actual_size != size or actual_sha256.lower() != sha256.lower():
                raise ReleaseError(
                    f"Gitee 镜像内容不匹配：size={actual_size}，sha256={actual_sha256}")
            return
        except urllib.error.HTTPError as exc:
            last_error = exc
        except (urllib.error.URLError, OSError) as exc:
            last_error = exc
        if attempt < 2:
            time.sleep(3)
    raise ReleaseError(f"无法下载 Gitee 镜像进行校验：{last_error}") from None


def ensure_gitee_mirror(version: str, notes: str, artifact: Path, sha256: str, size: int,
                        token: str, log=print) -> Dict[str, Any]:
    asset_name = f"account-book-v{version}.apk"
    if artifact.stat().st_size != size:
        raise ReleaseError(f"待上传 APK 大小与 version.json 不一致：{artifact}")
    digest = hashlib.sha256()
    with artifact.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest().lower() != sha256.lower():
        raise ReleaseError(f"待上传 APK 的 SHA-256 与 version.json 不一致：{artifact}")
    release = find_mirror_release(version)
    if release is None:
        release = _create_release(token, version, notes)
        log(f"Gitee：已创建国内镜像 Release {mirror_tag(version)}")
    asset = _asset(release, asset_name)
    if asset is None:
        release_id = release.get("id")
        if not isinstance(release_id, int):
            raise ReleaseError("Gitee 镜像 Release 缺少 id，无法上传附件")
        log(f"Gitee：正在上传 {asset_name}（{size} 字节）…")
        try:
            _upload_asset(token, release_id, asset_name, artifact)
        except ReleaseError:
            time.sleep(3)
            if _wait_for_asset(version, asset_name, attempts=4) is None:
                raise
        asset = _wait_for_asset(version, asset_name)
        if asset is None:
            raise ReleaseError("Gitee 上传后未查到镜像附件，请稍后重新运行本脚本")
    download_url = asset.get("browser_download_url")
    if not isinstance(download_url, str) or not download_url:
        download_url = mirror_url(version)
    _verify_download(download_url, size, sha256)
    log(f"Gitee 国内镜像已校验：{mirror_url(version)}")
    log(f"镜像 SHA-256：{sha256}")
    return release


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="上传并校验正式版 APK 的 Gitee 国内镜像")
    parser.add_argument("version", help="要镜像的正式版本号 X.Y.Z（与 update/version.json 一致）")
    args = parser.parse_args(argv)
    try:
        parse_version(args.version)
        version_data = load_json(VERSION_FILE)
        if version_data.get("versionName") != args.version:
            raise ReleaseError("请求的版本与 update/version.json 的 versionName 不一致")
        artifact = ROOT / "apk" / f"account-book-v{args.version}.apk"
        if not artifact.is_file():
            raise ReleaseError(f"镜像 APK 不存在：{artifact}")
        ensure_gitee_mirror(
            args.version, str(version_data.get("changelog", "")), artifact,
            str(version_data["sha256"]), int(version_data["size"]), find_gitee_token())
        print("Gitee 国内镜像同步完成")
        return 0
    except ReleaseError as exc:
        print(f"错误：{exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""account-book 正式版发布脚本（GitHub Releases）。

在本地干净的主分支上：递增 Android versionCode（版本展示名按语义版本）、构建并校验
专用发布签名的 APK、提交版本与更新元数据、创建 GitHub Release 并上传 APK、上传同一 APK
到 Gitee 国内镜像 Release、推送 main，最后把兼容元数据同步到 Gitee master。
CI 只构建 Debug，不负责正式发布。

用法：python scripts/release.py X.Y.Z "面向用户的更新说明" [--dry-run]
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import traceback
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from release_common import (HISTORY_FILE, ROOT, VERSION_FILE, ReleaseError, load_json,
                            parse_version, upsert_history, validate_history_document,
                            write_json)
from sync_gitee import find_gitee_token, sync_gitee
from gitee_mirror import ensure_gitee_mirror, mirror_url

GITHUB_OWNER = "WWWWq111"
GITHUB_REPO = "account-book"
GITHUB_BRANCH = "main"
GITHUB_API = "https://api.github.com"
GITHUB_REPO_API = f"{GITHUB_API}/repos/{GITHUB_OWNER}/{GITHUB_REPO}"
GITEE_OWNER = "Qinwwww453"
GITEE_REPO = "account-book"
USER_AGENT = "account-book-release/1.0"
# 与 6.2.1 及此前正式版的签名证书一致；更换密钥会被发布脚本拒绝。
EXPECTED_RELEASE_CERT_SHA256 = "1a414a44b1f760cd85fa4ebec614a2125ad5a3bdf7811152194be87c2ba804dd"
BUILD_FILE = ROOT / "app" / "build.gradle.kts"
README_FILE = ROOT / "README.md"
APK_DIR = ROOT / "apk"
RELEASE_APK = ROOT / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
RELEASE_FILES = (BUILD_FILE, README_FILE, VERSION_FILE, HISTORY_FILE)


class RollbackError(RuntimeError):
    pass


def run_command(args: List[Any], capture: bool = True, check: bool = True,
                cwd: Path = ROOT, display: Optional[str] = None) -> subprocess.CompletedProcess:
    command = [str(arg) for arg in args]
    label = display or command[0]
    try:
        completed = subprocess.run(command, cwd=str(cwd), text=True, encoding="utf-8",
                                   errors="replace", capture_output=capture)
    except OSError as exc:
        raise ReleaseError(f"无法启动 {label}：{exc}") from None
    if check and completed.returncode != 0:
        detail = ""
        if capture:
            detail = ((completed.stdout or "") + "\n" + (completed.stderr or "")).strip()[-1200:]
        raise ReleaseError(f"{label} 失败（退出码 {completed.returncode}）" + (f"：\n{detail}" if detail else ""))
    return completed


def git(*args: str, check: bool = True, display: str = "git") -> subprocess.CompletedProcess:
    return run_command(["git", *args], check=check, display=display)


def git_text(*args: str) -> str:
    return git(*args).stdout.strip()


def parse_properties(path: Path) -> Dict[str, str]:
    result: Dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith(("#", "!")):
            continue
        match = re.match(r"([^=:]+?)\s*[=:]\s*(.*)$", line)
        if match:
            key = match.group(1).strip()
            value = re.sub(r"\\(.)", lambda m: m.group(1), match.group(2).strip())
            result[key] = value
    return result


def check_release_signing() -> None:
    path = ROOT / "keystore.properties"
    if not path.is_file():
        raise ReleaseError("缺少 keystore.properties，无法正式发布。请先配置专用 release 签名")
    props = parse_properties(path)
    missing = [key for key in ("storeFile", "storePassword", "keyAlias", "keyPassword") if not props.get(key)]
    if missing:
        raise ReleaseError("keystore.properties 缺少字段：" + ", ".join(missing))
    keystore = Path(props["storeFile"])
    if not keystore.is_absolute():
        keystore = ROOT / keystore
    if not keystore.is_file():
        raise ReleaseError(f"release keystore 不存在：{keystore}")


def find_apksigner() -> Path:
    sdk: Optional[Path] = None
    local_props = ROOT / "local.properties"
    if local_props.is_file():
        value = parse_properties(local_props).get("sdk.dir")
        if value:
            sdk = Path(value)
    if sdk is None:
        for env_name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
            value = os.environ.get(env_name)
            if value:
                sdk = Path(value)
                break
    if sdk is None:
        raise ReleaseError("找不到 Android SDK：请设置 ANDROID_HOME 或 local.properties 的 sdk.dir")
    build_tools = sdk / "build-tools"
    if not build_tools.is_dir():
        raise ReleaseError(f"Android SDK 缺少 build-tools：{build_tools}")
    candidates: List[Tuple[Tuple[int, ...], Path]] = []
    for child in build_tools.iterdir():
        exe = child / ("apksigner.bat" if os.name == "nt" else "apksigner")
        if exe.is_file():
            candidates.append((tuple(int(n) for n in re.findall(r"\d+", child.name)), exe))
    if not candidates:
        raise ReleaseError(f"{build_tools} 中找不到 apksigner；请安装 Android build-tools")
    candidates.sort(key=lambda item: item[0])
    return candidates[-1][1]


def verify_release_apk(apk: Path) -> str:
    apksigner = find_apksigner()
    completed = run_command([apksigner, "verify", "--verbose", "--print-certs", apk],
                            capture=True, check=False, display="apksigner verify")
    output = (completed.stdout or "") + "\n" + (completed.stderr or "")
    if completed.returncode != 0:
        raise ReleaseError("APK 签名校验未通过：\n" + output.strip()[-1600:])
    match = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F:]+)", output)
    if not match:
        raise ReleaseError("无法从 apksigner 输出读取 APK 签名证书 SHA-256")
    digest = match.group(1).replace(":", "").lower()
    if digest != EXPECTED_RELEASE_CERT_SHA256:
        raise ReleaseError("APK 不是由项目既有正式发布证书签名，已停止发布。\n"
                           f"实际证书 SHA-256：{digest}\n预期证书 SHA-256：{EXPECTED_RELEASE_CERT_SHA256}")
    return digest


def read_gradle_version() -> Tuple[int, str]:
    text = BUILD_FILE.read_text(encoding="utf-8")
    code_matches = re.findall(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$", text)
    name_matches = re.findall(r'(?m)^\s*versionName\s*=\s*"([^"]+)"\s*$', text)
    if len(code_matches) != 1 or len(name_matches) != 1:
        raise ReleaseError("无法在 app/build.gradle.kts 的 defaultConfig 中唯一确定 versionCode/versionName")
    return int(code_matches[0]), name_matches[0]


def plan_release(target: str, notes: str, current_code: int, current_name: str,
                 version_data: Dict[str, Any], history_data: Dict[str, Any]) -> Tuple[int, Dict[str, Any]]:
    target_tuple = parse_version(target)
    current_tuple = parse_version(current_name)
    entries = validate_history_document(history_data)
    metadata_code = version_data.get("versionCode")
    if not isinstance(metadata_code, int):
        raise ReleaseError("update/version.json 缺少整数 versionCode")
    metadata_name = version_data.get("versionName")
    if not isinstance(metadata_name, str):
        raise ReleaseError("update/version.json 缺少 versionName")
    all_codes = [current_code, metadata_code] + [int(item["versionCode"]) for item in entries]
    if target_tuple == current_tuple:
        # 首个 GitHub 版本已在源码中准备好（1.0.0 / 62），发布时沿用这个 versionCode。
        code = current_code
        if any(existing > code for existing in all_codes):
            raise ReleaseError("源码 versionCode 小于已有版本，拒绝复用或回退版本号")
        for item in entries:
            if item["versionCode"] == code and item["versionName"] != target:
                raise ReleaseError(f"versionCode {code} 已被 {item['versionName']} 使用")
        if metadata_code == code and metadata_name != target:
            raise ReleaseError(f"versionCode {code} 已被 version.json 中的 {metadata_name} 使用")
        if metadata_name == target and metadata_code != code:
            raise ReleaseError("update/version.json 与源码的 versionName 相同但 versionCode 不一致")
    else:
        if target_tuple <= current_tuple:
            raise ReleaseError(f"新版本号 {target} 必须大于当前 {current_name}")
        code = max(all_codes) + 1
        # versionCode 单调递增，是判断元数据新旧的唯一依据。首次迁移时 versionName
        # 从 6.2.1 重置为 1.0.0，旧 metadata 的名字不能按语义版本与新名字比较。
        if metadata_name != current_name and metadata_code >= current_code:
            raise ReleaseError("update/version.json 比源码版本更新或 versionCode 未落后，请先检查仓库状态")
    entry = {
        "versionName": target,
        "versionCode": code,
        "date": datetime.now().astimezone().date().isoformat(),
        "changelog": notes,
    }
    return code, entry



def update_source_version(code: int, name: str) -> None:
    text = BUILD_FILE.read_text(encoding="utf-8")
    text, count_code = re.subn(r"(?m)^(\s*versionCode\s*=\s*)\d+(\s*)$",
                              lambda m: f"{m.group(1)}{code}{m.group(2)}", text, count=1)
    text, count_name = re.subn(r'(?m)^(\s*versionName\s*=\s*)"([^"]+)"(\s*)$',
                              lambda m: f'{m.group(1)}"{name}"{m.group(3)}', text, count=1)
    if count_code != 1 or count_name != 1:
        raise ReleaseError("无法安全更新 app/build.gradle.kts 的版本号")
    BUILD_FILE.write_text(text, encoding="utf-8", newline="\n")
    readme = README_FILE.read_text(encoding="utf-8")
    readme, count_readme = re.subn(r"(?m)^- 当前版本：v[^\s（]+（versionCode \d+）\s*$",
                                   f"- 当前版本：v{name}（versionCode {code}）", readme, count=1)
    if count_readme != 1:
        raise ReleaseError("README.md 找不到唯一的「- 当前版本：v…（versionCode …）」行")
    README_FILE.write_text(readme, encoding="utf-8", newline="\n")


def build_release_apk() -> Path:
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    if not wrapper.is_file():
        raise ReleaseError("找不到 Gradle Wrapper")
    print("正在构建正式版（assembleRelease）…", flush=True)
    run_command([wrapper, "assembleRelease", "--no-daemon", "--stacktrace", "--console=plain"],
                capture=False, display="Gradle assembleRelease")
    if not RELEASE_APK.is_file():
        raise ReleaseError(f"正式构建完成但找不到 APK：{RELEASE_APK}")
    return RELEASE_APK


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def find_github_token() -> str:
    for env_name in ("GH_TOKEN", "GITHUB_TOKEN"):
        value = os.environ.get(env_name)
        if value:
            return value.strip()
    path = ROOT / ".github_token"
    if path.is_file():
        token = path.read_text(encoding="utf-8").strip()
        if token:
            return token
    raise ReleaseError("缺少 GitHub 令牌：设置 GH_TOKEN/GITHUB_TOKEN，或在仓库根目录创建被忽略的 .github_token")


def github_request(method: str, url: str, token: str, payload: Optional[Dict[str, Any]] = None,
                   raw: Optional[bytes] = None, content_type: Optional[str] = None,
                   timeout: int = 120) -> Any:
    headers = {
        "Accept": "application/vnd.github+json",
        "Authorization": f"Bearer {token}",
        "User-Agent": USER_AGENT,
        "X-GitHub-Api-Version": "2022-11-28",
    }
    data = raw
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        content_type = "application/json"
    if content_type:
        headers["Content-Type"] = content_type
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    safe_url = url.split("?", 1)[0]
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read()
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:1000]
        raise ReleaseError(f"GitHub API {method} {safe_url} 返回 HTTP {exc.code}：{detail}") from None
    except (urllib.error.URLError, OSError) as exc:
        raise ReleaseError(f"无法连接 GitHub API（{method} {safe_url}）：{exc}") from None
    if not body:
        return None
    try:
        return json.loads(body.decode("utf-8"))
    except ValueError as exc:
        raise ReleaseError(f"GitHub API 未返回合法 JSON（{method} {safe_url}）：{exc}") from None


def preflight_github(token: str) -> None:
    repo = github_request("GET", GITHUB_REPO_API, token)
    if not isinstance(repo, dict):
        raise ReleaseError("无法读取 GitHub 仓库信息")
    if repo.get("archived"):
        raise ReleaseError("GitHub 仓库已归档，无法发布")
    permissions = repo.get("permissions") or {}
    if not permissions.get("push"):
        raise ReleaseError("当前 GitHub 令牌没有推送/发布权限")
    if repo.get("default_branch") and repo.get("default_branch") != GITHUB_BRANCH:
        raise ReleaseError(f"GitHub 默认分支应为 {GITHUB_BRANCH}，实际为 {repo.get('default_branch')}")


def verify_git_preflight(tag: str) -> str:
    branch = git_text("branch", "--show-current")
    if branch != GITHUB_BRANCH:
        raise ReleaseError(f"当前分支是 {branch!r}，只能在 {GITHUB_BRANCH} 上发布")
    status = git_text("status", "--porcelain", "--untracked-files=normal")
    if status:
        raise ReleaseError("工作区不干净，请先提交或清理改动：\n" + status)
    try:
        origin_url = git_text("remote", "get-url", "origin")
    except ReleaseError:
        raise ReleaseError("没有 origin 远端，请先配置为 GitHub 仓库") from None
    accepted = [f"https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}",
                f"https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}.git",
                f"git@github.com:{GITHUB_OWNER}/{GITHUB_REPO}",
                f"git@github.com:{GITHUB_OWNER}/{GITHUB_REPO}.git",
                f"ssh://git@github.com/{GITHUB_OWNER}/{GITHUB_REPO}",
                f"ssh://git@github.com/{GITHUB_OWNER}/{GITHUB_REPO}.git"]
    if origin_url.rstrip("/") not in accepted:
        raise ReleaseError(f"origin 不是 GitHub 仓库 {GITHUB_OWNER}/{GITHUB_REPO}：{origin_url}")
    head = git_text("rev-parse", "HEAD")
    refs = git_text("ls-remote", "origin")
    ref_map: Dict[str, str] = {}
    for line in refs.splitlines():
        if line.strip():
            sha, name = line.split(None, 1)
            ref_map[name] = sha
    remote_main = ref_map.get(f"refs/heads/{GITHUB_BRANCH}")
    if remote_main is not None:
        if remote_main != head:
            raise ReleaseError("GitHub origin/main 与本地 HEAD 不一致，请先同步再发布")
    elif ref_map:
        raise ReleaseError("GitHub 远端没有 main 分支但存在其它引用，请先检查仓库状态")
    if f"refs/tags/{tag}" in ref_map:
        raise ReleaseError(f"GitHub 远端已存在标签 {tag}，拒绝覆盖已发布版本")
    if git("rev-parse", "--verify", "--quiet", f"refs/tags/{tag}", check=False).returncode == 0:
        raise ReleaseError(f"本地已存在标签 {tag}，请先检查是否已经发布")
    return head


def check_git_commit_identity() -> None:
    if not git("config", "user.name", check=False).stdout.strip() or not git("config", "user.email", check=False).stdout.strip():
        raise ReleaseError("缺少 Git 提交身份，请先设置 user.name 与 user.email")


def snapshot_release_files() -> Dict[Path, bytes]:
    return {path: path.read_bytes() for path in RELEASE_FILES}


def restore_release_files(backup: Dict[Path, bytes]) -> None:
    for path, content in backup.items():
        path.write_bytes(content)


def rollback_unpublished(head_before: str, tag: str, backup: Dict[Path, bytes],
                         release_id: Optional[int], tag_pushed: bool) -> None:
    problems: List[str] = []
    if release_id is not None:
        # 仍处于草稿阶段才会走到这里。清理失败不覆盖原始错误，只提示人工检查。
        token = find_github_token()
        try:
            github_request("DELETE", f"{GITHUB_REPO_API}/releases/{release_id}", token)
        except ReleaseError as exc:
            problems.append(f"删除 GitHub 草稿 {release_id} 失败：{exc}")
    if tag_pushed:
        try:
            git("push", "origin", f":refs/tags/{tag}", display="git push --delete")
        except ReleaseError as exc:
            problems.append(f"删除远端标签 {tag} 失败：{exc}")
    try:
        if git_text("rev-parse", "HEAD") != head_before:
            git("reset", "--mixed", head_before)
    except ReleaseError as exc:
        problems.append(f"回退本地发布提交失败：{exc}")
    try:
        if git("rev-parse", "--verify", "--quiet", f"refs/tags/{tag}", check=False).returncode == 0:
            git("tag", "-d", tag)
    except ReleaseError as exc:
        problems.append(f"删除本地标签 {tag} 失败：{exc}")
    try:
        restore_release_files(backup)
    except OSError as exc:
        problems.append(f"恢复版本文件失败：{exc}")
    for problem in problems:
        print(f"回滚警告：{problem}", file=sys.stderr)
    if not problems:
        print("本次发布已回滚：本地未保留发布提交/标签，未留下远端 Release。", flush=True)


def print_recovery_after_publish(version: str) -> None:
    print("GitHub Release 已公开；不再自动回滚。请在当前仓库按顺序补完（前两步可重复运行，已完成的会校验后跳过）：", file=sys.stderr)
    print(f"  1. python scripts/gitee_mirror.py {version}", file=sys.stderr)
    print("  2. git push origin refs/heads/main", file=sys.stderr)
    print("  3. python scripts/sync_gitee.py", file=sys.stderr)


def run_release(version: str, notes: str, dry_run: bool) -> int:
    tag = f"v{version}"
    check_release_signing()
    check_git_commit_identity()
    head_before = verify_git_preflight(tag)
    current_code, current_name = read_gradle_version()
    version_data = load_json(VERSION_FILE)
    history_data = load_json(HISTORY_FILE)
    code, entry = plan_release(version, notes, current_code, current_name, version_data, history_data)
    github_token: Optional[str] = None
    gitee_token: Optional[str] = None
    if not dry_run:
        github_token = find_github_token()
        gitee_token = find_gitee_token()
        preflight_github(github_token)
    else:
        print("预检通过：只构建与校验，不调用 GitHub/Gitee 写接口，不提交、不推送。", flush=True)
    backup = snapshot_release_files()
    release_id: Optional[int] = None
    tag_pushed = False
    published = False
    try:
        update_source_version(code, version)
        apk_source = build_release_apk()
        certificate = verify_release_apk(apk_source)
        APK_DIR.mkdir(parents=True, exist_ok=True)
        artifact = APK_DIR / f"account-book-v{version}.apk"
        shutil.copy2(apk_source, artifact)
        size = artifact.stat().st_size
        sha256 = sha256_file(artifact)
        history_data = upsert_history(history_data, entry)
        version_data = {
            "versionCode": code,
            "versionName": version,
            "urls": [
                mirror_url(version),
                f"https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/download/{tag}/account-book-v{version}.apk",
            ],
            "sha256": sha256,
            "size": size,
            "changelog": notes,
            "force": False,
        }
        write_json(HISTORY_FILE, history_data)
        write_json(VERSION_FILE, version_data)
        print(f"APK 校验通过：v{version}（versionCode {code}），{size} 字节", flush=True)
        print(f"SHA-256：{sha256}", flush=True)
        print(f"发布证书指纹：{certificate}", flush=True)
        if dry_run:
            print(f"预览产物：{artifact}")
            print("version.json 预览：")
            print(json.dumps(version_data, ensure_ascii=False, indent=2))
            print("预演完成：正式命令需人工执行；本次未提交、未推送、未发布。")
            return 0
        assert github_token is not None and gitee_token is not None
        git("add", "--", "app/build.gradle.kts", "README.md", "update/version.json", "update/history.json")
        # 首版可能已经在源码与元数据中准备好；重复构建哈希一致时无需制造空提交。
        if git("diff", "--cached", "--quiet", check=False).returncode != 0:
            git("commit", "-m", f"chore：发布 {tag}")
        git("tag", tag)
        git("push", "origin", f"refs/tags/{tag}")
        tag_pushed = True
        release = github_request("POST", f"{GITHUB_REPO_API}/releases", github_token, {
            "tag_name": tag,
            "target_commitish": git_text("rev-parse", "HEAD"),
            "name": tag,
            "body": notes,
            "draft": True,
            "prerelease": False,
            "generate_release_notes": False,
        })
        if not isinstance(release, dict) or not isinstance(release.get("id"), int):
            raise ReleaseError("GitHub 未返回 Release id")
        release_id = release["id"]
        upload_url = release.get("upload_url", "").split("{", 1)[0]
        if not upload_url:
            raise ReleaseError("GitHub 未返回 Release 上传地址")
        upload_url = upload_url + "?" + urllib.parse.urlencode({"name": f"account-book-v{version}.apk"})
        asset = github_request("POST", upload_url, github_token, raw=artifact.read_bytes(),
                               content_type="application/vnd.android.package-archive", timeout=300)
        if not isinstance(asset, dict):
            raise ReleaseError("GitHub 未返回上传后的附件信息")
        if asset.get("size") != size or asset.get("state") != "uploaded":
            raise ReleaseError(f"GitHub 附件校验失败：size={asset.get('size')!r}, state={asset.get('state')!r}")
        digest = asset.get("digest")
        if digest and digest != f"sha256:{sha256}":
            raise ReleaseError(f"GitHub 附件摘要不匹配：{digest}")
        published_release = github_request("PATCH", f"{GITHUB_REPO_API}/releases/{release_id}", github_token,
                                           {"draft": False})
        if not isinstance(published_release, dict) or published_release.get("draft") is not False:
            raise ReleaseError("GitHub Release 未成功转为公开状态")
        published = True
        print(f"GitHub Release 已公开：{published_release.get('html_url', tag)}", flush=True)
        ensure_gitee_mirror(version, notes, artifact, sha256, size, gitee_token)
        print("Gitee 国内镜像已上传并校验，元数据的下载顺序为国内镜像优先、GitHub 备用。", flush=True)
        git("push", "origin", f"refs/heads/{GITHUB_BRANCH}")
        print("GitHub main 已更新，应用内检查更新开始生效。", flush=True)
        sync_gitee(version_data, history_data, gitee_token)
        print(f"发布完成：{tag}。Gitee 国内镜像与兼容元数据均已同步。", flush=True)
        return 0
    except BaseException as exc:
        if not published:
            expected = isinstance(exc, (ReleaseError, KeyboardInterrupt))
            if not expected:
                traceback.print_exc()
            try:
                rollback_unpublished(head_before, tag, backup, release_id, tag_pushed)
            except BaseException as rollback_exc:
                print(f"回滚过程异常，请立即人工检查：{rollback_exc}", file=sys.stderr)
            if isinstance(exc, KeyboardInterrupt):
                print("发布被中断，已回滚。", file=sys.stderr)
            elif isinstance(exc, ReleaseError):
                print(f"错误：{exc}", file=sys.stderr)
            return 1
        expected = isinstance(exc, (ReleaseError, KeyboardInterrupt))
        if not expected:
            traceback.print_exc()
        if isinstance(exc, ReleaseError):
            print(f"警告：{exc}", file=sys.stderr)
        elif isinstance(exc, KeyboardInterrupt):
            print("警告：发布已公开后操作被中断。", file=sys.stderr)
        print_recovery_after_publish(version)
        return 1
    finally:
        if dry_run:
            restore_release_files(backup)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="构建并发布 account-book 正式版到 GitHub Releases")
    parser.add_argument("version", help="新的语义版本号 X.Y.Z")
    parser.add_argument("notes", help="面向用户的更新说明；多行用引号和换行")
    parser.add_argument("--dry-run", action="store_true", help="仅本地构建、签名校验与预览；不提交、不推送、不发布")
    args = parser.parse_args(argv)
    notes = args.notes.strip()
    if not notes:
        parser.error("更新说明不能为空")
    try:
        parse_version(args.version)
        return run_release(args.version, notes, args.dry_run)
    except ReleaseError as exc:
        print(f"错误：{exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

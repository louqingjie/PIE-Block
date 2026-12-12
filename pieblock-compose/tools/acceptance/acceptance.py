#!/usr/bin/env python3
"""PIE-Block 迁移验收：Kotlin CLI 与 Dart CLI 的 codegen 逐字节对拍。

背景（见 pieblock-compose/ARCHITECTURE.md）：Dart 实现是唯一行为基准。本脚本
独立于 Kotlin 实现代码，只通过命令行契约比对，不读取 Kotlin 源码、不修改任何
工程 / golden / 构建文件。

期望侧（唯一 oracle）：
    dart run packages/pieblock_core/bin/pieblock.dart codegen <工程.pieproj>
    约定 stdout = main.c 源码（逐字节比较），stderr = 人类可读摘要，
    退出码 = Dart CLI 契约（0 成功 / 2 校验失败 / 3 IO 或格式错误 / 4 生成失败）。

实际侧（Kotlin 迁移实现）解析优先级：
    1. --kotlin-cmd / PIEBLOCK_KOTLIN_CLI（shell 命令片段，后接 "codegen <文件>"）；
    2. pieblock-compose/cli/build/install/cli/bin/cli（Gradle installDist 产物）；
    3. --allow-gradle-run / PIEBLOCK_ALLOW_GRADLE_RUN=1 时的
       cd pieblock-compose && ./gradlew --no-daemon -q :cli:run --args="codegen <文件>"
       （仅作最后手段：Gradle 可能把构建输出混入 stdout，且较慢）。

用例（共 30 个）：
    fixtures  9 个：packages/pieblock_core/test/fixtures/*.pieproj
    templates 4 个：assets/templates/*.pieproj
    golden   17 个：tui/parity/golden/codegen/codegen.json 的 cases（document 写入临时
                    .pieproj；golden 自带的 source/error 仅作为附加基准检查，不参与
                    通过/失败判定——以 Dart CLI 输出为准）。

可选 validate 对拍（--validate）：Dart CLI 与 Kotlin CLI 的 validate JSON 语义比较，
非致命，只写入报告。

退出码：0 全部一致 / 1 存在差异 / 2 环境或依赖缺失 / 3 Kotlin CLI 未就绪。
零第三方依赖：仅 Python 标准库。临时文件全部在 mktemp 目录中，默认自动清理。
详细文档见同目录 README.md。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any

# ---------------------------------------------------------------------------
# 常量与约定
# ---------------------------------------------------------------------------

EXIT_OK = 0
EXIT_DIFF = 1
EXIT_ENV = 2
EXIT_NOT_READY = 3

SCHEMA = "pieblock-acceptance/codegen-parity"
SCHEMA_VERSION = 1

GROUPS = ("fixtures", "templates", "golden")
GROUPS_ORDER = {name: index for index, name in enumerate(GROUPS)}
EXPECTED_COUNTS = {"fixtures": 9, "templates": 4, "golden": 17}

FIXTURES_REL = "packages/pieblock_core/test/fixtures"
TEMPLATES_REL = "assets/templates"
GOLDEN_CODEGEN_REL = "tui/parity/golden/codegen/codegen.json"
DART_CLI_REL = "packages/pieblock_core/bin/pieblock.dart"
INSTALL_DIST_REL = "cli/build/install/cli/bin/cli"

# Kotlin CLI 若仍是迁移占位入口（cli/src/main/kotlin/.../Main.kt 的 scaffold），
# 输出里会出现该标记；命中时按“未就绪”处理，而不是把 30 个差异当成实现回归。
SCAFFOLD_MARKERS = ("kotlin port scaffold", "迁移占位")

EXIT_REASONS = {
    EXIT_OK: "全部用例逐字节一致",
    EXIT_DIFF: "存在逐字节差异",
    EXIT_ENV: "环境或依赖缺失（Dart 期望侧不可用 / 用例缺失 / 报告写入失败）",
    EXIT_NOT_READY: "Kotlin CLI 未就绪（KOTLIN_CLI_NOT_READY）",
}

DEFAULT_TIMEOUT_SECONDS = 120
DEFAULT_GRADLE_TIMEOUT_SECONDS = 900
DEFAULT_CONTENT_LIMIT_BYTES = 65536
MAX_PRINTED_FAILURES = 8
MAX_PRINTED_GOLDEN_DRIFT = 6


class EnvError(RuntimeError):
    """环境/依赖不满足：报告后以退出码 2 结束，绝不 crash。"""


# ---------------------------------------------------------------------------
# 数据结构
# ---------------------------------------------------------------------------


@dataclass
class Case:
    """一个待对拍用例。"""

    group: str
    name: str
    project: Path
    project_display: str
    expect_success: bool
    golden_error: str | None = None
    golden_source: bytes | None = None
    expected: dict[str, Any] | None = None
    actual: dict[str, Any] | None = None
    golden_meta: dict[str, Any] | None = None
    skip_reason: str | None = None


@dataclass
class Context:
    """一次运行的环境上下文。"""

    args: argparse.Namespace
    repo: Path
    compose: Path
    tmp: Path
    dart: list[str]
    dart_version: str | None = None
    notes: list[str] = field(default_factory=list)


# ---------------------------------------------------------------------------
# 子进程执行（超时 / 进程组 / 绝不抛异常）
# ---------------------------------------------------------------------------


def run_command(
    command: list[str],
    cwd: Path,
    timeout: float,
) -> dict[str, Any]:
    """运行命令并捕获字节输出；失败一律转成结果字典，不抛异常。

    returns: {
        exitCode: int | None,   # None = 无法启动或超时被杀
        stdout: bytes, stderr: bytes,
        timedOut: bool, spawnError: str | None, durationSeconds: float,
    }
    """
    started = time.monotonic()
    result: dict[str, Any] = {
        "exitCode": None,
        "stdout": b"",
        "stderr": b"",
        "timedOut": False,
        "spawnError": None,
        "durationSeconds": 0.0,
    }
    try:
        process = subprocess.Popen(
            command,
            cwd=str(cwd),
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            start_new_session=True,
        )
    except (OSError, ValueError) as exc:
        result["spawnError"] = f"{type(exc).__name__}: {exc}"
        result["durationSeconds"] = round(time.monotonic() - started, 3)
        return result

    try:
        stdout, stderr = process.communicate(timeout=timeout)
        result["exitCode"] = process.returncode
        result["stdout"] = stdout or b""
        result["stderr"] = stderr or b""
    except subprocess.TimeoutExpired:
        # Gradle/Kotlin CLI 可能派生孙进程；只杀自己的进程组，避免残留。
        result["timedOut"] = True
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except (ProcessLookupError, PermissionError):
            pass
        try:
            stdout, stderr = process.communicate(timeout=10)
        except subprocess.TimeoutExpired:
            stdout, stderr = b"", b""
        result["stdout"] = stdout or b""
        result["stderr"] = stderr or b""
    finally:
        result["durationSeconds"] = round(time.monotonic() - started, 3)
        if process.poll() is None:
            # 理论上只在超时分支出现，保险再杀一次。
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except (ProcessLookupError, PermissionError):
                pass
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                pass
    return result


# ---------------------------------------------------------------------------
# 环境检查
# ---------------------------------------------------------------------------


def resolve_repo_root() -> Path:
    configured = (
        os.environ.get("PIEBLOCK_ACCEPTANCE_REPO_ROOT")
        or os.environ.get("PIEBLOCK_REPO_ROOT")
        or ""
    ).strip()
    if configured:
        return Path(configured).expanduser().resolve()
    # 脚本位于 <仓库根>/pieblock-compose/tools/acceptance/acceptance.py
    return Path(__file__).resolve().parents[3]


def check_repo_layout(ctx: Context, groups: list[str]) -> None:
    missing: list[str] = []
    if not (ctx.repo / DART_CLI_REL).is_file():
        missing.append(DART_CLI_REL)
    if "fixtures" in groups and not (ctx.repo / FIXTURES_REL).is_dir():
        missing.append(FIXTURES_REL)
    if "templates" in groups and not (ctx.repo / TEMPLATES_REL).is_dir():
        missing.append(TEMPLATES_REL)
    if "golden" in groups and not (ctx.repo / GOLDEN_CODEGEN_REL).is_file():
        missing.append(GOLDEN_CODEGEN_REL)
    if missing:
        raise EnvError(
            f"仓库根目录 {ctx.repo} 缺少验收所需路径：\n  - "
            + "\n  - ".join(missing)
            + "\n可用 PIEBLOCK_REPO_ROOT 指定正确的仓库根目录。"
        )
    if not ctx.compose.is_dir():
        ctx.notes.append(f"pieblock-compose 目录不存在：{ctx.compose}（Kotlin CLI 只能靠环境变量指定）")


def probe_dart(ctx: Context) -> None:
    result = run_command(ctx.dart + ["--version"], cwd=ctx.repo, timeout=30)
    if result["spawnError"]:
        raise EnvError(
            f"找不到 Dart 可执行文件：{' '.join(ctx.dart)}"
            f"（{result['spawnError']}）\n"
            "请安装 Dart/Flutter，或用 PIEBLOCK_DART 指定 dart 路径。"
        )
    if result["timedOut"]:
        raise EnvError(f"`{' '.join(ctx.dart)} --version` 超时。")
    text = (result["stderr"] or b"").decode("utf-8", errors="replace").strip()
    if not text:
        text = (result["stdout"] or b"").decode("utf-8", errors="replace").strip()
    if result["exitCode"] != 0:
        raise EnvError(
            f"`{' '.join(ctx.dart)} --version` 失败（退出码 {result['exitCode']}）：{text}"
        )
    ctx.dart_version = text.splitlines()[0].strip() if text else None


# ---------------------------------------------------------------------------
# 用例发现
# ---------------------------------------------------------------------------


def _safe_file_stem(name: str) -> str:
    stem = re.sub(r"[^0-9A-Za-z_.-]+", "_", name).strip("._-")
    return stem or "case"


def _sorted_pieproj(directory: Path) -> list[Path]:
    return sorted(
        (path for path in directory.iterdir() if path.is_file() and path.name.endswith(".pieproj")),
        key=lambda path: path.name,
    )


def discover_cases(ctx: Context, groups: list[str]) -> list[Case]:
    cases: list[Case] = []
    filter_text = (ctx.args.filter or "").strip().lower()

    def included(case_group: str, case_name: str) -> bool:
        if not filter_text:
            return True
        haystacks = (case_name.lower(), f"{case_group}/{case_name}".lower())
        return any(filter_text in haystack for haystack in haystacks)

    if "fixtures" in groups:
        for path in _sorted_pieproj(ctx.repo / FIXTURES_REL):
            if included("fixtures", path.name):
                cases.append(
                    Case(
                        group="fixtures",
                        name=path.name,
                        project=path,
                        project_display=f"{FIXTURES_REL}/{path.name}",
                        expect_success=True,
                    )
                )

    if "templates" in groups:
        for path in _sorted_pieproj(ctx.repo / TEMPLATES_REL):
            if included("templates", path.name):
                cases.append(
                    Case(
                        group="templates",
                        name=path.name,
                        project=path,
                        project_display=f"{TEMPLATES_REL}/{path.name}",
                        expect_success=True,
                    )
                )

    if "golden" in groups:
        golden_path = ctx.repo / GOLDEN_CODEGEN_REL
        try:
            raw = golden_path.read_text(encoding="utf-8")
            payload = json.loads(raw)
        except (OSError, UnicodeDecodeError) as exc:
            raise EnvError(f"读取 golden 文件失败：{golden_path}（{exc}）") from exc
        except json.JSONDecodeError as exc:
            raise EnvError(f"golden 文件不是合法 JSON：{golden_path}（{exc}）") from exc
        entries = payload.get("cases") if isinstance(payload, dict) else None
        if not isinstance(entries, list):
            raise EnvError(f"golden 文件缺少 cases 数组：{golden_path}")
        outdir = ctx.tmp / "golden"
        outdir.mkdir(parents=True, exist_ok=True)
        for index, entry in enumerate(entries):
            if not isinstance(entry, dict):
                ctx.notes.append(f"golden cases[{index}] 不是对象，已跳过")
                continue
            name = str(entry.get("name") or f"case_{index}")
            if not included("golden", name):
                continue
            document = entry.get("document")
            if not isinstance(document, dict):
                raise EnvError(f"golden 用例 {name} 缺少 document 对象，无法生成临时 .pieproj")
            project = outdir / f"{_safe_file_stem(name)}.pieproj"
            # 直接写 golden 里的 document JSON；CLI 侧再走 fromJson/迁移，覆盖旧格式。
            project.write_text(
                json.dumps(document, ensure_ascii=False, indent=2) + "\n",
                encoding="utf-8",
            )
            source = entry.get("source")
            golden_error = entry.get("error")
            cases.append(
                Case(
                    group="golden",
                    name=name,
                    project=project,
                    project_display=f"{GOLDEN_CODEGEN_REL}#{name}",
                    expect_success=isinstance(source, str),
                    golden_error=golden_error if isinstance(golden_error, str) else None,
                    golden_source=source.encode("utf-8") if isinstance(source, str) else None,
                )
            )

    cases.sort(key=lambda case: (GROUPS_ORDER.get(case.group, 99), case.name))
    return cases


# ---------------------------------------------------------------------------
# 期望侧：Dart CLI
# ---------------------------------------------------------------------------


def run_dart(ctx: Context, case: Case, subcommand: str) -> dict[str, Any]:
    return run_command(
        ctx.dart + ["run", DART_CLI_REL, subcommand, str(case.project)],
        cwd=ctx.repo,
        timeout=ctx.args.timeout,
    )


def collect_expected_side(ctx: Context, cases: list[Case]) -> list[dict[str, Any]]:
    """跑 Dart 期望侧，返回 oracle 异常列表（空 = 期望侧可用）。"""
    failures: list[dict[str, Any]] = []
    for case in cases:
        result = run_dart(ctx, case, "codegen")
        case.expected = result
        if ctx.args.verbose:
            print(
                f"[dart] {case.group}/{case.name}: rc={result['exitCode']} "
                f"stdout={len(result['stdout'])}B {result['durationSeconds']}s"
            )
        if result["spawnError"] or result["timedOut"]:
            failures.append(
                {
                    "case": case.group,
                    "name": case.name,
                    "reason": result["spawnError"] or "Dart CLI 调用超时",
                }
            )
        elif case.expect_success and result["exitCode"] != 0:
            failures.append(
                {
                    "case": case.group,
                    "name": case.name,
                    "reason": f"Dart CLI 对有效工程返回非零退出码 {result['exitCode']}："
                    f"{summarize_stderr(result['stderr']) or '（无 stderr）'}",
                }
            )
        elif case.expect_success and not result["stdout"]:
            failures.append(
                {"case": case.group, "name": case.name, "reason": "Dart CLI 对有效工程输出为空"}
            )
    return failures


# ---------------------------------------------------------------------------
# 实际侧：Kotlin CLI
# ---------------------------------------------------------------------------


def resolve_kotlin(ctx: Context) -> dict[str, Any]:
    """解析 Kotlin CLI 运行方式；state=ready 时才真正调用。"""
    cli_arg = (ctx.args.kotlin_cmd or "").strip()
    env_cmd = (os.environ.get("PIEBLOCK_KOTLIN_CLI") or "").strip()
    env_cmd = cli_arg or env_cmd
    install_bin = ctx.compose / INSTALL_DIST_REL
    allow_gradle = bool(ctx.args.allow_gradle_run) or os.environ.get(
        "PIEBLOCK_ALLOW_GRADLE_RUN", ""
    ).strip() == "1"

    info: dict[str, Any] = {
        "state": "not-ready",
        "mode": None,
        "command": None,
        "reason": None,
        "installDistPath": str(install_bin),
        "installDistExists": install_bin.is_file(),
        "gradleFallbackAllowed": allow_gradle,
        "scaffoldDetected": False,
        "sourcesChecked": {
            "PIEBLOCK_KOTLIN_CLI": env_cmd or None,
            "installDist": str(install_bin) if install_bin.is_file() else None,
        },
    }

    if env_cmd:
        info.update(state="ready", mode="env", command=env_cmd)
        return info

    if install_bin.is_file():
        if not os.access(install_bin, os.X_OK):
            info["reason"] = f"installDist 产物不可执行（缺少执行权限）：{install_bin}"
            return info
        info.update(state="ready", mode="install-dist", command=str(install_bin))
        return info

    if allow_gradle:
        gradlew = ctx.compose / "gradlew"
        if not gradlew.is_file():
            info["reason"] = f"找不到 Gradle wrapper：{gradlew}"
            return info
        info.update(
            state="ready",
            mode="gradle-run",
            command=(
                'cd pieblock-compose && ./gradlew --no-daemon -q :cli:run '
                '--args="codegen <工程.pieproj>"'
            ),
        )
        ctx.notes.append(
            "已启用 Gradle :cli:run 回退：stdout 可能混入构建输出、每次调用都有构建开销；"
            "正式验收请优先 installDist 产物或 PIEBLOCK_KOTLIN_CLI。"
        )
        return info

    info["reason"] = (
        "未指定 PIEBLOCK_KOTLIN_CLI/--kotlin-cmd，且 installDist 产物不存在："
        f"{install_bin}。\n"
        "可先构建：cd pieblock-compose && ./gradlew :cli:installDist；"
        "或用 PIEBLOCK_KOTLIN_CLI 指向已构建的 CLI；"
        "或加 --allow-gradle-run 临时回退到 Gradle :cli:run。"
    )
    return info


def run_kotlin(ctx: Context, kotlin: dict[str, Any], case: Case, subcommand: str) -> dict[str, Any]:
    mode = kotlin["mode"]
    project = str(case.project)
    if mode == "env":
        # 把命令片段交给 bash 求值，参数安全地通过 "$@" 透传（后续再追加 codegen <文件>）。
        command = [
            "bash",
            "-c",
            kotlin["command"] + ' "$@"',
            "pieblock-kotlin-cli",
            subcommand,
            project,
        ]
        return run_command(command, cwd=ctx.repo, timeout=ctx.args.timeout)
    if mode == "install-dist":
        return run_command(
            [kotlin["command"], subcommand, project],
            cwd=ctx.repo,
            timeout=ctx.args.timeout,
        )
    if mode == "gradle-run":
        # Gradle 的 --args 会按空白切分；路径含空格时补引号（临时目录/仓库路径一般不含空格）。
        gradle_args = f"{subcommand} {project}"
        if " " in project or "\t" in project:
            gradle_args = f'{subcommand} "{project}"'
        return run_command(
            ["./gradlew", "--no-daemon", "-q", ":cli:run", f"--args={gradle_args}"],
            cwd=ctx.compose,
            timeout=ctx.args.gradle_timeout,
        )
    raise EnvError(f"内部错误：未知 Kotlin CLI 模式 {mode}")


def kotlin_abort_reason(
    ctx: Context, kotlin: dict[str, Any], result: dict[str, Any]
) -> tuple[str | None, str | None]:
    """返回 (中止类型, 原因)；None 表示继续。"""
    if result["spawnError"]:
        return "not-ready", f"无法执行 Kotlin CLI：{result['spawnError']}"
    if result["timedOut"]:
        # 单例超时按用例失败记录，继续跑其余用例。
        return None, None
    combined = (result["stdout"] + result["stderr"]).decode("utf-8", errors="replace").lower()
    for marker in SCAFFOLD_MARKERS:
        if marker in combined:
            return "scaffold", "Kotlin CLI 输出命中迁移占位 scaffold 标记（cli 仍是占位入口）"
    if kotlin["mode"] == "env" and result["exitCode"] in (126, 127):
        return "not-ready", f"PIEBLOCK_KOTLIN_CLI 无法执行（退出码 {result['exitCode']}）"
    return None, None


def collect_actual_side(
    ctx: Context, kotlin: dict[str, Any], cases: list[Case]
) -> None:
    if kotlin["state"] != "ready":
        for case in cases:
            case.skip_reason = f"KOTLIN_CLI_NOT_READY：{kotlin['reason'] or 'Kotlin CLI 不可用'}"
        return
    for index, case in enumerate(cases):
        result = run_kotlin(ctx, kotlin, case, "codegen")
        case.actual = result
        if ctx.args.verbose:
            print(
                f"[kotlin] {case.group}/{case.name}: rc={result['exitCode']} "
                f"stdout={len(result['stdout'])}B {result['durationSeconds']}s"
            )
        abort_kind, abort_reason = kotlin_abort_reason(ctx, kotlin, result)
        if abort_kind:
            if abort_kind == "scaffold":
                kotlin["state"] = "scaffold"
                kotlin["scaffoldDetected"] = True
            else:
                kotlin["state"] = "not-ready"
            kotlin["reason"] = abort_reason
            for rest in cases[index + 1 :]:
                rest.skip_reason = f"Kotlin CLI 提前中止：{abort_reason}"
            return


# ---------------------------------------------------------------------------
# 字节比较与文本工具
# ---------------------------------------------------------------------------


def sha256_of(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _lines_count(data: bytes) -> int:
    if not data:
        return 0
    return data.count(b"\n") + (0 if data.endswith(b"\n") else 1)


def summarize_stderr(data: bytes, limit: int = 500) -> str | None:
    text = (data or b"").decode("utf-8", errors="replace")
    for line in text.splitlines():
        stripped = line.strip()
        if stripped:
            return stripped[:limit]
    return None


def content_for_report(data: bytes, limit: int) -> tuple[str, bool]:
    """报告中的 expected/actual 文本：超过上限按字节截断（可复现）。"""
    if len(data) <= limit:
        return data.decode("utf-8", errors="replace"), False
    truncated = data[:limit].decode("utf-8", errors="replace")
    return truncated, True


def _locate(data: bytes, index: int) -> tuple[int | None, int | None, str | None]:
    """返回 (行号, 列号, 行内容预览)，行号/列号 1 起，列按字节计。"""
    if index < 0 or index >= len(data):
        return None, None, None
    line = data.count(b"\n", 0, index) + 1
    last_newline = data.rfind(b"\n", 0, index)
    column = index - last_newline  # last_newline=-1 时为 index+1
    start = last_newline + 1
    end = data.find(b"\n", index)
    if end < 0:
        end = len(data)
    preview = data[start:end].decode("utf-8", errors="replace").rstrip("\r")[:200]
    return line, column, preview


def first_difference(expected: bytes, actual: bytes) -> dict[str, Any] | None:
    """逐字节找首个差异，返回位置/长度/首差异行预览。"""
    if expected == actual:
        return None
    common = min(len(expected), len(actual))
    index = 0
    while index < common and expected[index] == actual[index]:
        index += 1
    line, column, expected_preview = _locate(expected, index)
    _, _, actual_preview = _locate(actual, index)
    return {
        "index": index,
        "line": line,
        "column": column,
        "expectedByte": expected[index] if index < len(expected) else None,
        "actualByte": actual[index] if index < len(actual) else None,
        "expectedLinePreview": expected_preview,
        "actualLinePreview": actual_preview,
        "expectedLength": len(expected),
        "actualLength": len(actual),
        "lengthDelta": len(actual) - len(expected),
    }


def result_meta(result: dict[str, Any]) -> dict[str, Any]:
    return {
        "stdoutSha256": sha256_of(result["stdout"]),
        "stdoutBytes": len(result["stdout"]),
        "stdoutLines": _lines_count(result["stdout"]),
        "stderrSummary": summarize_stderr(result["stderr"]),
        "stderrBytes": len(result["stderr"]),
        "exitCode": result["exitCode"],
        "timedOut": result["timedOut"],
        "spawnError": result["spawnError"],
        "durationSeconds": result["durationSeconds"],
    }


def build_case_record(ctx: Context, case: Case) -> dict[str, Any]:
    limit = ctx.args.content_limit
    record: dict[str, Any] = {
        "case": case.group,
        "name": case.name,
        "projectPath": case.project_display,
        "expected": None,
        "actual": None,
        "expectedTruncated": False,
        "actualTruncated": False,
        "exitCode": None,
        "expectedExitCode": None,
        "exitCodeMatch": None,
        "stdoutMatch": None,
        "pass": None,
        "skipped": False,
        "skipReason": None,
        "diffFirst": None,
        "timedOut": False,
        "notes": [],
    }

    if case.expected is not None:
        expected_text, truncated = content_for_report(case.expected["stdout"], limit)
        record["expected"] = expected_text
        record["expectedTruncated"] = truncated
        record["expectedExitCode"] = case.expected["exitCode"]
        record["expectedMeta"] = result_meta(case.expected)

    if case.actual is None:
        record["skipped"] = True
        record["skipReason"] = case.skip_reason or "实际侧未运行"
        record["notes"] = [record["skipReason"]]
        return record

    actual_text, truncated = content_for_report(case.actual["stdout"], limit)
    record["actual"] = actual_text
    record["actualTruncated"] = truncated
    record["exitCode"] = case.actual["exitCode"]
    record["actualMeta"] = result_meta(case.actual)

    if record.get("expectedMeta") is not None:
        record["stdoutMatch"] = case.expected["stdout"] == case.actual["stdout"]
        if not record["stdoutMatch"]:
            record["diffFirst"] = first_difference(case.expected["stdout"], case.actual["stdout"])
        record["exitCodeMatch"] = (
            case.expected["exitCode"] == case.actual["exitCode"]
            and not case.actual["timedOut"]
        )
        record["timedOut"] = case.actual["timedOut"]
        record["pass"] = bool(
            record["stdoutMatch"]
            and record["exitCodeMatch"]
            and not case.actual["spawnError"]
        )
        if case.actual["spawnError"]:
            record["notes"].append(f"Kotlin CLI 启动失败：{case.actual['spawnError']}")
        if case.actual["timedOut"]:
            record["notes"].append(
                f"Kotlin CLI 超时（单次上限 {ctx.args.timeout}s，Gradle 回退为 "
                f"{ctx.args.gradle_timeout}s）"
            )
        if case.expected["spawnError"] or case.expected["timedOut"]:
            record["notes"].append("Dart 期望侧调用异常，期望值不可信")
    return record


# ---------------------------------------------------------------------------
# golden 附加基准（不参与通过/失败，只提示 golden 是否过期）
# ---------------------------------------------------------------------------


def check_golden_source(cases: list[Case]) -> dict[str, Any]:
    summary: dict[str, Any] = {
        "checked": 0,
        "consistent": 0,
        "drifted": 0,
        "errorCases": 0,
        "errorBehaviorOk": 0,
        "drifting": [],
        "errorBehaviorOff": [],
    }
    for case in cases:
        if case.group != "golden" or case.expected is None:
            continue
        meta: dict[str, Any] = {
            "hasSource": case.golden_source is not None,
            "goldenError": case.golden_error,
        }
        if case.golden_source is not None:
            summary["checked"] += 1
            consistent = case.expected["stdout"] == case.golden_source
            meta["consistent"] = consistent
            meta["goldenSourceBytes"] = len(case.golden_source)
            if consistent:
                summary["consistent"] += 1
            else:
                summary["drifted"] += 1
                meta["diffFirst"] = first_difference(case.golden_source, case.expected["stdout"])
                summary["drifting"].append(
                    {
                        "name": case.name,
                        "expectedBytes": len(case.expected["stdout"]),
                        "goldenBytes": len(case.golden_source),
                        "diffFirst": meta["diffFirst"],
                    }
                )
        elif case.golden_error is not None:
            summary["errorCases"] += 1
            behavior_ok = (
                case.expected["exitCode"] not in (0, None)
                and len(case.expected["stdout"]) == 0
            )
            meta["errorBehaviorOk"] = behavior_ok
            if behavior_ok:
                summary["errorBehaviorOk"] += 1
            else:
                summary["errorBehaviorOff"].append(
                    {
                        "name": case.name,
                        "dartExitCode": case.expected["exitCode"],
                        "stdoutBytes": len(case.expected["stdout"]),
                    }
                )
        case.golden_meta = meta
    return summary


# ---------------------------------------------------------------------------
# 可选 validate 对拍（非致命）
# ---------------------------------------------------------------------------


def _json_type_name(value: Any) -> str:
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "bool"
    if isinstance(value, (int, float)):
        return "number"
    if isinstance(value, str):
        return "string"
    if isinstance(value, list):
        return "array"
    if isinstance(value, dict):
        return "object"
    return type(value).__name__


def collect_json_diff(expected: Any, actual: Any, path: str, found: list[str], limit: int) -> None:
    if len(found) >= limit:
        return
    if expected == actual:
        return
    if isinstance(expected, dict) and isinstance(actual, dict):
        for key in sorted(set(expected) | set(actual), key=str):
            sub_path = f"{path}.{key}" if path else str(key)
            if key not in actual:
                found.append(f"{sub_path}（Kotlin 缺失）")
            elif key not in expected:
                found.append(f"{sub_path}（Kotlin 多出）")
            else:
                collect_json_diff(expected[key], actual[key], sub_path, found, limit)
        return
    if isinstance(expected, list) and isinstance(actual, list):
        for index in range(max(len(expected), len(actual))):
            sub_path = f"{path}[{index}]"
            if index >= len(actual):
                found.append(f"{sub_path}（Kotlin 缺失）")
            elif index >= len(expected):
                found.append(f"{sub_path}（Kotlin 多出）")
            else:
                collect_json_diff(expected[index], actual[index], sub_path, found, limit)
        return
    found.append(f"{path or '$'}（期望 {_json_type_name(expected)}，实际 {_json_type_name(actual)}）")


def run_validate_checks(ctx: Context, kotlin: dict[str, Any], cases: list[Case]) -> dict[str, Any]:
    entries: list[dict[str, Any]] = []
    checked = 0
    passed = 0
    for case in cases:
        if ctx.args.verbose:
            print(f"[validate] {case.group}/{case.name}")
        dart_result = run_dart(ctx, case, "validate")
        kotlin_result = run_kotlin(ctx, kotlin, case, "validate")
        entry: dict[str, Any] = {
            "case": case.group,
            "name": case.name,
            "dartExitCode": dart_result["exitCode"],
            "kotlinExitCode": kotlin_result["exitCode"],
            "exitCodeMatch": None,
            "jsonEqual": None,
            "diffPaths": [],
            "pass": None,
            "note": None,
        }
        problem: str | None = None
        if dart_result["spawnError"] or dart_result["timedOut"]:
            problem = f"Dart validate 调用异常：{dart_result['spawnError'] or '超时'}"
        elif kotlin_result["spawnError"] or kotlin_result["timedOut"]:
            problem = f"Kotlin validate 调用异常：{kotlin_result['spawnError'] or '超时'}"
        else:
            checked += 1
            entry["exitCodeMatch"] = dart_result["exitCode"] == kotlin_result["exitCode"]
            dart_json: Any = None
            kotlin_json: Any = None
            dart_ok = False
            kotlin_ok = False
            try:
                dart_json = json.loads(dart_result["stdout"].decode("utf-8"))
                dart_ok = True
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                problem = f"Dart validate stdout 不是合法 JSON：{exc}"
            try:
                kotlin_json = json.loads(kotlin_result["stdout"].decode("utf-8"))
                kotlin_ok = True
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                if problem is None:
                    problem = f"Kotlin validate stdout 不是合法 JSON：{exc}"
            if problem is None and dart_ok and kotlin_ok:
                entry["jsonEqual"] = dart_json == kotlin_json
                if not entry["jsonEqual"]:
                    collect_json_diff(dart_json, kotlin_json, "", entry["diffPaths"], 20)
                entry["pass"] = bool(entry["exitCodeMatch"] and entry["jsonEqual"])
                if entry["pass"]:
                    passed += 1
        if problem is not None:
            entry["note"] = problem
            entry["pass"] = False
        entries.append(entry)

    # 统计：json 比较失败（pass=False 且无异常）与调用/解析异常（note 非空）分开计数。
    failed = sum(
        1 for entry in entries if entry.get("pass") is False and not entry.get("note")
    )
    errors = sum(1 for entry in entries if entry.get("note"))
    return {
        "enabled": True,
        "checked": checked,
        "passed": passed,
        "failed": failed,
        "errors": errors,
        "entries": entries,
    }


# ---------------------------------------------------------------------------
# 报告与人类摘要
# ---------------------------------------------------------------------------


def build_report(
    ctx: Context,
    cases: list[Case],
    records: list[dict[str, Any]],
    groups: list[str],
    kotlin: dict[str, Any],
    oracle_failures: list[dict[str, Any]],
    golden_summary: dict[str, Any],
    validate_info: dict[str, Any] | None,
    exit_code: int,
) -> dict[str, Any]:
    groups: dict[str, Any] = {}
    for group in GROUPS:
        group_cases = [record for record in records if record["case"] == group]
        groups[group] = {
            "total": len(group_cases),
            "passed": sum(1 for record in group_cases if record["pass"] is True),
            "failed": sum(1 for record in group_cases if record["pass"] is False),
            "skipped": sum(1 for record in group_cases if record["pass"] is None),
            "expectedCount": EXPECTED_COUNTS[group],
        }
    dart_nonzero = sum(
        1
        for case in cases
        if case.expected is not None
        and not case.expected["spawnError"]
        and not case.expected["timedOut"]
        and case.expected["exitCode"] != 0
    )
    report = {
        "schema": SCHEMA,
        "schemaVersion": SCHEMA_VERSION,
        "generatedAt": datetime.now().astimezone().isoformat(timespec="seconds"),
        "repoRoot": str(ctx.repo),
        "options": {
            "groups": list(groups),
            "filter": ctx.args.filter,
            "validate": bool(ctx.args.validate),
            "allowGradleRun": bool(ctx.args.allow_gradle_run),
            "timeoutSeconds": ctx.args.timeout,
            "gradleTimeoutSeconds": ctx.args.gradle_timeout,
            "contentLimitBytes": ctx.args.content_limit,
        },
        "tooling": {
            "python": sys.version.split()[0],
            "dartCommand": " ".join(ctx.dart),
            "dartVersion": ctx.dart_version,
        },
        "kotlinCli": kotlin,
        "environment": {
            "ok": not oracle_failures,
            "oracleFailures": oracle_failures,
            "notes": ctx.notes,
        },
        "goldenSourceCheck": golden_summary,
        "cases": records,
        "summary": {
            "total": len(records),
            "passed": sum(1 for record in records if record["pass"] is True),
            "failed": sum(1 for record in records if record["pass"] is False),
            "skipped": sum(1 for record in records if record["pass"] is None),
            "groups": groups,
            "dartExpected": {
                "runs": len(cases),
                "nonZeroExit": dart_nonzero,
                "failures": oracle_failures,
            },
            "validate": validate_info,
        },
        "exitCode": exit_code,
        "exitCodeReason": EXIT_REASONS.get(exit_code, "未知"),
        "notes": ctx.notes,
    }
    return report


def write_report(path_value: str, report: dict[str, Any]) -> Path:
    path = Path(path_value).expanduser().resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return path


def _fmt_byte(value: int | None) -> str:
    if value is None:
        return "EOF"
    return f"0x{value:02X}"


def _write_indented(out: Any, prefix: str, text: str | None) -> None:
    """把可能多行的诊断文本按行加缩进输出。"""
    if not text:
        return
    lines = str(text).splitlines()
    for index, line in enumerate(lines):
        lead = prefix if index == 0 else " " * len(prefix)
        out.write(f"{lead}{line}\n")


def _print_failure(record: dict[str, Any], out: Any) -> None:
    out.write(f"  ✗ {record['case']}/{record['name']}\n")
    diff = record.get("diffFirst")
    if diff is not None:
        out.write(
            "      stdout 不一致：首个差异 @ byte "
            f"{diff['index']}（行 {diff['line']}，列 {diff['column']}）"
            f"期望 {_fmt_byte(diff['expectedByte'])} / 实际 {_fmt_byte(diff['actualByte'])}；"
            f"期望 {diff['expectedLength']} B / 实际 {diff['actualLength']} B"
            f"（差 {diff['lengthDelta']:+d} B）\n"
        )
        if diff.get("expectedLinePreview") is not None:
            out.write(f"      期望行：{diff['expectedLinePreview']}\n")
        if diff.get("actualLinePreview") is not None:
            out.write(f"      实际行：{diff['actualLinePreview']}\n")
    if record.get("exitCodeMatch") is False:
        out.write(
            f"      退出码不一致：期望 {record['expectedExitCode']} / 实际 {record['exitCode']}"
            "\n"
        )
    actual_meta = record.get("actualMeta") or {}
    if record.get("timedOut"):
        out.write("      Kotlin CLI 本次调用超时（结果不可信）\n")
    if actual_meta.get("stderrSummary"):
        out.write(f"      实际 stderr：{actual_meta['stderrSummary']}\n")
    for note in record.get("notes") or []:
        out.write(f"      备注：{note}\n")


def print_human_summary(
    ctx: Context,
    report: dict[str, Any],
    report_path: Path | None,
) -> None:
    out = sys.stdout
    kotlin = report["kotlinCli"]
    summary = report["summary"]
    out.write("\n")
    out.write("PIE-Block codegen 对拍验收（Dart CLI 期望侧 vs Kotlin CLI 实际侧）\n")
    out.write(f"  仓库：{report['repoRoot']}\n")
    dart_version = report["tooling"].get("dartVersion") or "（未检测到版本）"
    out.write(f"  Dart：{dart_version}（命令：{report['tooling']['dartCommand']}）\n")
    out.write(f"  时间：{report['generatedAt']}\n")

    out.write("\n[用例覆盖]\n")
    selected_groups = report.get("options", {}).get("groups") or list(GROUPS)
    for group in selected_groups:
        info = summary["groups"][group]
        marker = "" if info["total"] == info["expectedCount"] else f"（预期 {info['expectedCount']}）"
        out.write(f"  {group}: {info['total']} 个{marker}\n")
    dart_info = summary["dartExpected"]
    out.write(
        f"  期望侧（Dart CLI）生成：{dart_info['runs']} 次调用，"
        f"非零退出 {dart_info['nonZeroExit']} 个（golden 中预期失败的用例）\n"
    )

    oracle_failures = (report.get("environment") or {}).get("oracleFailures") or []
    if oracle_failures:
        out.write("\n[期望侧异常]\n")
        out.write("  Dart CLI（唯一 oracle）对以下有效工程未能正常生成 expected：\n")
        for failure in oracle_failures[:MAX_PRINTED_FAILURES]:
            out.write(f"  ✗ {failure.get('case')}/{failure.get('name')}：{failure.get('reason')}\n")
        if len(oracle_failures) > MAX_PRINTED_FAILURES:
            out.write(f"  … 其余 {len(oracle_failures) - MAX_PRINTED_FAILURES} 个见 JSON 报告\n")

    out.write("\n[实际侧 Kotlin CLI]\n")
    state = kotlin.get("state")
    if state == "ready":
        out.write(f"  状态：就绪（{kotlin.get('mode')}）\n")
        out.write(f"  命令：{kotlin.get('command')}\n")
    elif state == "scaffold":
        out.write("  状态：KOTLIN_CLI_NOT_READY（检测到迁移占位 scaffold 入口）\n")
        _write_indented(out, "  原因：", kotlin.get("reason"))
    else:
        out.write("  状态：KOTLIN_CLI_NOT_READY\n")
        _write_indented(out, "  原因：", kotlin.get("reason"))

    if state in ("not-ready", "scaffold"):
        out.write("  启用方式（任选其一）：\n")
        out.write("    · 构建产物：cd pieblock-compose && ./gradlew :cli:installDist\n")
        out.write(
            "    · 指定命令：PIEBLOCK_KOTLIN_CLI='./pieblock-compose/cli/build/install/cli/bin/cli' "
            "tools/acceptance/run.sh\n"
        )
        out.write(
            "    · 临时回退：tools/acceptance/run.sh --allow-gradle-run（较慢，stdout 可能混入构建输出）\n"
        )

    out.write("\n[结果]\n")
    out.write(
        f"  总计 {summary['total']}：通过 {summary['passed']} / 失败 {summary['failed']} / "
        f"跳过 {summary['skipped']}\n"
    )
    failures = [record for record in report["cases"] if record["pass"] is False]
    if failures:
        out.write("  失败明细（最多列 %d 个）：\n" % MAX_PRINTED_FAILURES)
        for record in failures[:MAX_PRINTED_FAILURES]:
            _print_failure(record, out)
        if len(failures) > MAX_PRINTED_FAILURES:
            out.write(f"  … 其余 {len(failures) - MAX_PRINTED_FAILURES} 个失败用例见 JSON 报告\n")

    golden = report.get("goldenSourceCheck") or {}
    if golden and "golden" in selected_groups:
        out.write("\n[golden 附加基准（不参与判定，仅供定位 golden 是否过期）]\n")
        out.write(
            f"  有 source 的 {golden['checked']} 个 golden 用例中，"
            f"与当前 Dart CLI 一致 {golden['consistent']} 个、不一致 {golden['drifted']} 个\n"
        )
        if golden["errorCases"]:
            out.write(
                f"  预期失败的 {golden['errorCases']} 个用例中，"
                f"Dart CLI 行为符合预期 {golden['errorBehaviorOk']} 个\n"
            )
        if golden["drifted"]:
            out.write(
                "  ⚠ golden/codegen.json 与当前 Dart CLI 已有差异（golden 过期；按 ARCHITECTURE，"
                "验收以 Dart CLI 输出为准，不要用 golden 作为 Kotlin 目标的唯一依据）\n"
            )
            for item in golden["drifting"][:MAX_PRINTED_GOLDEN_DRIFT]:
                diff = item.get("diffFirst") or {}
                out.write(
                    f"    · {item['name']}：Dart {item['expectedBytes']} B / golden "
                    f"{item['goldenBytes']} B"
                    f"（首个差异 @ byte {diff.get('index')}，行 {diff.get('line')}）\n"
                )
            rest = len(golden["drifting"]) - MAX_PRINTED_GOLDEN_DRIFT
            if rest > 0:
                out.write(f"    … 其余 {rest} 个见 JSON 报告\n")
        for item in golden.get("errorBehaviorOff") or []:
            out.write(
                f"    · {item['name']}：golden 预期校验失败，但 Dart CLI 退出码 "
                f"{item['dartExitCode']}、stdout {item['stdoutBytes']} B（golden 可能过期）\n"
            )

    validate_info = summary.get("validate")
    if validate_info:
        if validate_info.get("skipped"):
            out.write(f"\n[validate 对拍]\n  跳过：{validate_info.get('skipReason')}\n")
        else:
            errors = validate_info.get("errors", 0)
            out.write(
                f"\n[validate 对拍]（--validate 开启，非致命）\n"
                f"  已比较 {validate_info['checked']} 个用例："
                f"通过 {validate_info['passed']} / JSON 不一致 {validate_info['failed']}"
                + (f" / 调用或解析异常 {errors}" if errors else "")
                + "\n"
            )
            failed_entries = [
                entry for entry in validate_info.get("entries", []) if entry.get("pass") is False
            ]
            for entry in failed_entries[:MAX_PRINTED_FAILURES]:
                out.write(f"  ✗ {entry['case']}/{entry['name']}\n")
                if entry.get("note"):
                    out.write(f"      {entry['note']}\n")
                if entry.get("diffPaths"):
                    out.write("      首个差异字段：" + "；".join(entry["diffPaths"][:5]) + "\n")
            if len(failed_entries) > MAX_PRINTED_FAILURES:
                out.write("  … 其余见 JSON 报告\n")

    for note in report.get("notes") or []:
        out.write(f"\n[提示] {note}\n")
    if report_path is not None:
        out.write(f"\n[报告] 已写入 JSON：{report_path}（{report_path.stat().st_size} B）\n")

    exit_code = report["exitCode"]
    out.write(f"\n退出码 {exit_code}：{EXIT_REASONS.get(exit_code, '未知')}\n")
    out.flush()


# ---------------------------------------------------------------------------
# 参数解析 / 主流程
# ---------------------------------------------------------------------------


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="run.sh",
        description=(
            "PIE-Block 迁移验收：Kotlin CLI 与 Dart CLI 的 codegen 逐字节对拍"
            "（独立、可重复、零第三方依赖）。"
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "退出码：0 全部一致 / 1 存在差异 / 2 环境或依赖缺失 / 3 Kotlin CLI 未就绪。\n"
            "示例：\n"
            "  tools/acceptance/run.sh\n"
            "  tools/acceptance/run.sh --json /tmp/codegen-parity.json\n"
            "  PIEBLOCK_KOTLIN_CLI='./pieblock-compose/cli/build/install/cli/bin/cli' \\\n"
            "      tools/acceptance/run.sh --validate\n"
        ),
    )
    parser.add_argument(
        "--json",
        metavar="PATH",
        default=None,
        help="把机器可读 JSON 报告写入指定路径（目录不存在会自动创建）。",
    )
    parser.add_argument(
        "--only",
        metavar="GROUP",
        action="append",
        default=None,
        help="只跑指定组：fixtures / templates / golden，可重复或逗号分隔；默认全跑。",
    )
    parser.add_argument(
        "--filter",
        metavar="TEXT",
        default=None,
        help="只跑名称包含 TEXT（不区分大小写）的用例，便于单例调试。",
    )
    parser.add_argument(
        "--kotlin-cmd",
        metavar="CMD",
        default=None,
        help="指定 Kotlin CLI 命令（等价环境变量 PIEBLOCK_KOTLIN_CLI；后接 codegen <文件>）。",
    )
    parser.add_argument(
        "--allow-gradle-run",
        action="store_true",
        help=(
            "没有 installDist/环境变量时，允许回退 "
            '`./gradlew --no-daemon -q :cli:run --args="codegen <文件>"`（较慢，慎用）。'
        ),
    )
    parser.add_argument(
        "--validate",
        action="store_true",
        help="额外对拍 validate JSON（Dart vs Kotlin），非致命，只写入报告。",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=float(
            os.environ.get("PIEBLOCK_ACCEPTANCE_TIMEOUT", DEFAULT_TIMEOUT_SECONDS)
        ),
        metavar="SECONDS",
        help=f"Dart/Kotlin 单次调用超时秒数（默认 {DEFAULT_TIMEOUT_SECONDS}）。",
    )
    parser.add_argument(
        "--gradle-timeout",
        type=float,
        default=float(
            os.environ.get("PIEBLOCK_ACCEPTANCE_GRADLE_TIMEOUT", DEFAULT_GRADLE_TIMEOUT_SECONDS)
        ),
        metavar="SECONDS",
        help=f"Gradle :cli:run 单次调用超时秒数（默认 {DEFAULT_GRADLE_TIMEOUT_SECONDS}）。",
    )
    parser.add_argument(
        "--content-limit",
        type=int,
        default=int(
            os.environ.get(
                "PIEBLOCK_ACCEPTANCE_CONTENT_LIMIT", DEFAULT_CONTENT_LIMIT_BYTES
            )
        ),
        metavar="BYTES",
        help=(
            "JSON 报告中 expected/actual 文本的最大字节数（默认 "
            f"{DEFAULT_CONTENT_LIMIT_BYTES}；超出部分按字节截断，比较仍针对全文）。"
        ),
    )
    parser.add_argument(
        "--keep-temp",
        action="store_true",
        help="保留临时目录（golden 临时 .pieproj 等）并打印路径，便于排查；默认自动清理。",
    )
    parser.add_argument(
        "-v",
        "--verbose",
        action="store_true",
        help="逐用例打印调用结果（rc/字节数/耗时）。",
    )

    args = parser.parse_args(argv)
    groups = parse_groups(parser, args.only)
    args.groups_resolved = groups
    if args.json == "-":
        parser.error("--json 不支持 '-'，请指定报告文件路径")
    if args.timeout <= 0 or args.gradle_timeout <= 0:
        parser.error("--timeout/--gradle-timeout 必须为正数")
    if args.content_limit <= 0:
        parser.error("--content-limit 必须为正数")
    return args


def parse_groups(parser: argparse.ArgumentParser, raw: list[str] | None) -> list[str]:
    if not raw:
        return list(GROUPS)
    groups: list[str] = []
    for value in raw:
        for part in str(value).split(","):
            part = part.strip()
            if not part:
                continue
            if part not in GROUPS:
                parser.error(f"--only 只支持 {'/'.join(GROUPS)}，收到：{part}")
            if part not in groups:
                groups.append(part)
    if not groups:
        parser.error("--only 至少要指定一个组")
    return groups


def main(argv: list[str] | None = None) -> int:
    try:
        args = parse_args(argv if argv is not None else sys.argv[1:])
        groups = args.groups_resolved
        repo = resolve_repo_root()
        dart_cmd = shlex.split(
            os.environ.get("PIEBLOCK_DART", "dart").strip() or "dart"
        )
    except ValueError as exc:
        # argparse 的解析错误会以 SystemExit(2) 退出；这里只兜底环境变量里的
        # 数字/引号格式错误，保证不输出 Python 调用栈。
        print(f"参数或环境变量错误：{exc}", file=sys.stderr)
        return EXIT_ENV
    ctx = Context(
        args=args,
        repo=repo,
        compose=repo / "pieblock-compose",
        tmp=Path(tempfile.mkdtemp(prefix="pieblock-acceptance-")),
        dart=dart_cmd,
    )
    report_path: Path | None = None
    try:
        # 阶段 0：环境与用例准备（失败 -> 退出码 2，不 crash）
        try:
            check_repo_layout(ctx, groups)
            probe_dart(ctx)
            cases = discover_cases(ctx, groups)
        except EnvError as exc:
            print(f"环境错误：{exc}", file=sys.stderr)
            return EXIT_ENV
        if not cases:
            print(
                "环境错误：筛选后没有任何用例（检查 --only / --filter）。", file=sys.stderr
            )
            return EXIT_ENV
        if not args.filter:
            for group in groups:
                count = sum(1 for case in cases if case.group == group)
                expected = EXPECTED_COUNTS[group]
                if count != expected:
                    ctx.notes.append(
                        f"用例数 {group}={count} 与预期 {expected} 不同"
                        "（新增/删除 sample 时请同步更新本工具 README 的覆盖数字）"
                    )

        # 阶段 1：Dart 期望侧（唯一 oracle）
        oracle_failures = collect_expected_side(ctx, cases)
        golden_summary = check_golden_source(cases)

        # 阶段 2：Kotlin 实际侧
        kotlin = resolve_kotlin(ctx)
        if oracle_failures:
            for case in cases:
                case.skip_reason = "Dart 期望侧异常，未运行 Kotlin 实际侧"
        else:
            collect_actual_side(ctx, kotlin, cases)

        # 阶段 3：可选 validate 对拍（始终非致命）
        if args.validate:
            if kotlin["state"] != "ready":
                validate_info: dict[str, Any] | None = {
                    "enabled": True,
                    "skipped": True,
                    "skipReason": "Kotlin CLI 未就绪，未执行 validate 对拍",
                }
            elif oracle_failures:
                validate_info = {
                    "enabled": True,
                    "skipped": True,
                    "skipReason": "Dart 期望侧异常，未执行 validate 对拍",
                }
            else:
                try:
                    validate_info = run_validate_checks(ctx, kotlin, cases)
                except Exception as exc:  # 非致命：任何异常都只写报告
                    validate_info = {
                        "enabled": True,
                        "skipped": False,
                        "error": f"{type(exc).__name__}: {exc}",
                        "checked": 0,
                        "passed": 0,
                        "failed": 0,
                        "entries": [],
                    }
        else:
            validate_info = None

        # 阶段 4：生成用例记录（比较结果），并判定退出码
        records = [build_case_record(ctx, case) for case in cases]
        if oracle_failures:
            exit_code = EXIT_ENV
        elif kotlin["state"] in ("not-ready", "scaffold"):
            exit_code = EXIT_NOT_READY
        else:
            failed = sum(1 for record in records if record["pass"] is False)
            skipped = sum(1 for record in records if record["pass"] is None)
            if failed > 0 or skipped > 0:
                exit_code = EXIT_DIFF if failed > 0 else EXIT_NOT_READY
            else:
                exit_code = EXIT_OK
        report = build_report(
            ctx,
            cases,
            records,
            groups,
            kotlin,
            oracle_failures,
            golden_summary,
            validate_info,
            exit_code,
        )

        # 阶段 5：输出
        if args.json:
            try:
                report_path = write_report(args.json, report)
            except OSError as exc:
                print(f"报告写入失败：{args.json}（{exc}）", file=sys.stderr)
                exit_code = EXIT_ENV
                report["exitCode"] = exit_code
                report["exitCodeReason"] = EXIT_REASONS[exit_code]
        print_human_summary(ctx, report, report_path)
        return exit_code
    finally:
        if args.keep_temp:
            print(f"[临时目录] {ctx.tmp}（--keep-temp，未删除）")
        else:
            shutil.rmtree(ctx.tmp, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())

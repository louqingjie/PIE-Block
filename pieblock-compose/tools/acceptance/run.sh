#!/usr/bin/env bash
# PIE-Block 迁移验收：Kotlin CLI vs Dart CLI codegen 全量对拍。
#
# 期望侧：dart run packages/pieblock_core/bin/pieblock.dart codegen <工程>
# 实际侧：Kotlin CLI（PIEBLOCK_KOTLIN_CLI / installDist 产物 / Gradle :cli:run 回退）
#
# 用法（在本目录或任意目录执行均可）：
#   tools/acceptance/run.sh                 # 人类摘要 + 退出码
#   tools/acceptance/run.sh --json /tmp/codegen-parity.json
#   PIEBLOCK_KOTLIN_CLI='./pieblock-compose/cli/build/install/cli/bin/cli' \
#       tools/acceptance/run.sh
#
# 退出码：0 全部一致 / 1 存在差异 / 2 环境或依赖缺失 / 3 Kotlin CLI 未就绪。
# 详细说明见同目录 README.md；只依赖 bash、python3（标准库）、dart。

set -u -o pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# 本脚本位于 <仓库根>/pieblock-compose/tools/acceptance/。
if [ -n "${PIEBLOCK_ACCEPTANCE_REPO_ROOT:-}" ]; then
    REPO_ROOT="${PIEBLOCK_ACCEPTANCE_REPO_ROOT}"
elif [ -n "${PIEBLOCK_REPO_ROOT:-}" ]; then
    REPO_ROOT="${PIEBLOCK_REPO_ROOT}"
else
    REPO_ROOT="$(cd -- "${SCRIPT_DIR}/../../.." && pwd)"
fi
export PIEBLOCK_ACCEPTANCE_REPO_ROOT="${REPO_ROOT}"

PYTHON_BIN="${PIEBLOCK_PYTHON:-python3}"
if ! command -v "${PYTHON_BIN}" >/dev/null 2>&1; then
    echo "验收脚本需要 python3（只用标准库，无第三方依赖）：找不到 '${PYTHON_BIN}'。" >&2
    echo "可通过 PIEBLOCK_PYTHON=/path/to/python3 指定解释器。" >&2
    exit 2
fi

if [ ! -f "${REPO_ROOT}/packages/pieblock_core/bin/pieblock.dart" ]; then
    echo "仓库根目录不正确：${REPO_ROOT}" >&2
    echo "（缺少 packages/pieblock_core/bin/pieblock.dart；可用 PIEBLOCK_REPO_ROOT 指定仓库根。）" >&2
    exit 2
fi

exec "${PYTHON_BIN}" "${SCRIPT_DIR}/acceptance.py" "$@"

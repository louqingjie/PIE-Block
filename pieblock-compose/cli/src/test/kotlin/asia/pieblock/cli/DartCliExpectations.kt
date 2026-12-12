package asia.pieblock.cli

/**
 * Dart CLI 契约抓取（测试 oracle）：与 Kotlin 实现**独立**的期望文本。
 *
 * 抓取命令（2026-12-13，Dart SDK 3.13.7 / 仓库 HEAD）：
 *   dart run packages/pieblock_core/bin/pieblock.dart --help
 *   dart run packages/pieblock_core/bin/pieblock.dart describe
 *
 * 说明：`--help` / `describe` 没有进入 `golden/cli.json`（那份 golden 只覆盖
 * validate/codegen），所以按任务要求「以运行时 Dart 输出为准」把抓取结果原样
 * 内嵌在这里。Dart CLI 的文案或版本发布号变化时需要重新抓取并更新本文件。
 */
internal val DART_CLI_HELP_OUTPUT: String = """pieblock-cli — PIE-Block 工程命令行工具（只写提案，不编译不烧录）

用法：
  pieblock-cli validate <工程.pieproj>          校验配置，stdout 输出 JSON
  pieblock-cli codegen  <工程.pieproj> [--out f] 生成 main.c，stdout 输出纯 C 源码
  pieblock-cli propose  <工程.pieproj> --config <候选.pieproj> [--force]
                                             生成改动提案，等待用户在 PIE-Block 确认
  pieblock-cli describe                         输出机器可读的命令契约（JSON）
  pieblock-cli --help                           显示本帮助

输出约定：
  stdout 仅机器可读数据；stderr 仅人类可读的进度与错误。
  退出码：0 成功 / 1 参数错误 / 2 校验失败 / 3 IO或格式错误 / 4 生成失败 /
          5 内部错误 / 6 已有待处理提案（需 --force）。

"""

internal val DART_CLI_DESCRIBE_OUTPUT: String = """{"name":"pieblock-cli","version":"1.1.0","release":"1.10.0","formatVersion":23,"description":"PIE-Block 工程命令行工具：校验配置、生成代码、提交改动提案。","stdoutPolicy":"机器可读数据（validate/propose/describe=JSON, codegen=纯 C 源码）","stderrPolicy":"人类可读的进度与错误","exitCodes":{"0":"成功","1":"参数错误","2":"校验失败（存在 error 级问题）","3":"IO 或格式错误（文件不存在/JSON 非法/内容结构错误/版本不兼容）","4":"代码生成失败","5":"内部错误（兜底；设置 PIEBLOCK_DEBUG=1 可查看调用栈）","6":"已有待处理提案（未加 --force）"},"commands":[{"name":"validate","usage":"pieblock-cli validate <工程.pieproj>","stdout":"JSON: {ok, valid, project:{kind,format,sourceFormat}, counts:{errors,warnings}, issues:[{severity,kind,fieldPath,message,stepId}]}","note":"无论是否有问题都以 JSON 返回；valid=false 表示存在 error。"},{"name":"codegen","usage":"pieblock-cli codegen <工程.pieproj> [--out <main.c>]","stdout":"纯 C 源码（可直接在 shell 里重定向到文件）","stderr":"人类可读的生成摘要；失败时给出错误清单","note":"配置有 error 级问题时拒绝生成（与 GUI 行为一致）。"},{"name":"propose","usage":"pieblock-cli propose <工程.pieproj> --config <候选.pieproj> [--force]","stdout":"JSON: {ok, proposal, changed, paths, baseSha256, createdAt}","stderr":"提案摘要；失败时给出字段路径","note":"只写 <工程>.proposed，不改工程；候选必须是完整 .pieproj，且不得引入新的 error 级校验问题（工程原有的错误允许保留）；应用会在用户确认后写入。已有提案时需 --force 覆盖。"},{"name":"describe","usage":"pieblock-cli describe","stdout":"本命令契约（JSON）"}]}
"""

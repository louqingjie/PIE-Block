package asia.pieblock.cli

/**
 * 帮助文案（Dart CLI `_usage()` 的 stdout）。
 *
 * 逐字节对齐基准：`dart run packages/pieblock_core/bin/pieblock.dart --help`
 * （Dart 源码里的多行字符串同样以换行结尾，`stdout.writeln` 再补一个换行）。
 */
internal const val USAGE_TEXT: String = """pieblock-cli — PIE-Block 工程命令行工具（只写提案，不编译不烧录）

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

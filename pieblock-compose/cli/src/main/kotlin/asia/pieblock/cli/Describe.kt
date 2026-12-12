package asia.pieblock.cli

import asia.pieblock.core.model.CURRENT_FORMAT_VERSION
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.jsonObject

/**
 * `describe` 命令的机器可读契约（Dart CLI `_describe()` 的 JSON）。
 *
 * 字段顺序即 Dart `jsonEncode` 的键序：name → version → release → formatVersion →
 * description → stdoutPolicy → stderrPolicy → exitCodes → commands。
 * `release` / `formatVersion` 取当前 Dart 发布的常量值（`release.dart` 的
 * `pieblockRelease` 与 `ProjectDocument.formatVersion`）。
 */
internal object DescribeContract {
    fun json(): JsonObject = jsonObject {
        put("name", TOOL_NAME)
        put("version", CLI_VERSION)
        put("release", PIEBLOCK_RELEASE)
        put("formatVersion", CURRENT_FORMAT_VERSION)
        put("description", "PIE-Block 工程命令行工具：校验配置、生成代码、提交改动提案。")
        put("stdoutPolicy", "机器可读数据（validate/propose/describe=JSON, codegen=纯 C 源码）")
        put("stderrPolicy", "人类可读的进度与错误")
        putObject("exitCodes") {
            put("0", "成功")
            put("1", "参数错误")
            put("2", "校验失败（存在 error 级问题）")
            put("3", "IO 或格式错误（文件不存在/JSON 非法/内容结构错误/版本不兼容）")
            put("4", "代码生成失败")
            put("5", "内部错误（兜底；设置 PIEBLOCK_DEBUG=1 可查看调用栈）")
            put("6", "已有待处理提案（未加 --force）")
        }
        putArray(
            "commands",
            listOf(
                jsonObject {
                    put("name", "validate")
                    put("usage", "$TOOL_NAME validate <工程.pieproj>")
                    put(
                        "stdout",
                        "JSON: {ok, valid, project:{kind,format,sourceFormat}, " +
                            "counts:{errors,warnings}, issues:[{severity,kind,fieldPath,message,stepId}]}",
                    )
                    put("note", "无论是否有问题都以 JSON 返回；valid=false 表示存在 error。")
                },
                jsonObject {
                    put("name", "codegen")
                    put("usage", "$TOOL_NAME codegen <工程.pieproj> [--out <main.c>]")
                    put("stdout", "纯 C 源码（可直接在 shell 里重定向到文件）")
                    put("stderr", "人类可读的生成摘要；失败时给出错误清单")
                    put("note", "配置有 error 级问题时拒绝生成（与 GUI 行为一致）。")
                },
                jsonObject {
                    put("name", "propose")
                    put("usage", "$TOOL_NAME propose <工程.pieproj> --config <候选.pieproj> [--force]")
                    put("stdout", "JSON: {ok, proposal, changed, paths, baseSha256, createdAt}")
                    put("stderr", "提案摘要；失败时给出字段路径")
                    put(
                        "note",
                        "只写 <工程>.proposed，不改工程；候选必须是完整 .pieproj，" +
                            "且不得引入新的 error 级校验问题（工程原有的错误允许保留）；" +
                            "应用会在用户确认后写入。已有提案时需 --force 覆盖。",
                    )
                },
                jsonObject {
                    put("name", "describe")
                    put("usage", "$TOOL_NAME describe")
                    put("stdout", "本命令契约（JSON）")
                },
            ),
        )
    }
}

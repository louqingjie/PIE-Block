package asia.pieblock.toolchain

import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * 读取 Windows 工具链产出的文本文件（SDCC MAP、列表文件、Keil 日志）。
 *
 * SDCC/ASlink 与 Keil 在 Windows 上按系统 ANSI 代码页写这些文件：只要路径里有中文
 * （例如 `C:\\Users\\吕先生\\AppData\\...`），文件里就会出现 GBK 等非 UTF-8 字节，
 * 严格 UTF-8 解码会抛异常。
 *
 * 构建链只需要识别 ASCII 关键字、区域与符号名，因此这里按 UTF-8 宽松解码：非法
 * 字节替换为 U+FFFD，不中断构建（与 Dart `utf8.decode(allowMalformed: true)` 等价）。
 */
fun readToolOutputText(path: String): String {
    val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    return decoder.decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(Path.of(path)))).toString()
}

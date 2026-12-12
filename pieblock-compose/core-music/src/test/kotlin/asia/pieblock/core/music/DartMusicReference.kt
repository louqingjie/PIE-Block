package asia.pieblock.core.music

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.asStringOrNull
import asia.pieblock.core.model.objectOrEmpty
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream

/**
 * Dart 侧（packages/pieblock_core / lib）行为导出的对拍基准。
 *
 * 数据由仓库里真实的 Dart 实现生成（脚本只读 Dart 源码，跑完后把结果 gzip+base64
 * 内嵌在测试代码里，Kotlin 测试运行时不需要 Dart/Flutter）：
 * - `staff`：`buildStaffSong` / `staffLayoutX` / `staffBarLineXs` /
 *   [MusicTimeline.segments] / [MusicTimeline.soundingSpans] / `overlapCount`；
 * - `spellings`：`spellPitch` 音名与谱表步数（-7…7 调号 × 128 音高）；
 * - `firmwareC`：`emitStaffFirmwareTables` 全文（逐字节比对）；
 * - `frequencyTable`：固件 `musicFrequencies` 的 128 项整数表；
 * - `debugCues` / `debugWav` / `musicWav`：提示音曲线、48kHz 带限 WAV 与
 *   22.05kHz 方波预览 WAV 的字节摘要（SHA-256）。
 *
 * 参考数据随 Dart 实现更新时需要重新生成（见 task-10 报告里的生成说明）。
 */
internal object DartMusicReference {
    private val gzipBase64: String = """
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
AA==
"""

    val root: JsonObject by lazy { JsonParser.parseObject(decompress()) }

    private fun decompress(): String {
        val compressed = Base64.getMimeDecoder().decode(gzipBase64)
        val stream = GZIPInputStream(ByteArrayInputStream(compressed))
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** 某个 staff 用例的完整参考对象：`events` / `layout` / `segments` / `soundingSpans` / `overlapCount`。 */
    fun staffCase(name: String): JsonObject = root.objectOrEmpty("staff").objectOrEmpty(name)

    /** `spellPitch` 参考：某个调号下 128 个音高的 `[name, trebleStep, bassStep, trebleLedger]`。 */
    fun spellings(fifths: Int): List<SpellingReference> {
        val items = root.objectOrEmpty("spellings").get(fifths.toString()).asArrayOrNull()?.items
            ?: error("缺少 spellings[$fifths]")
        return items.map { item ->
            val parts = item.asArrayOrNull()!!.items
            SpellingReference(
                name = parts[0].asStringOrNull()!!,
                trebleStep = parts[1].asIntOrNull()!!,
                bassStep = parts[2].asIntOrNull()!!,
                trebleLedger = parts[3].asIntOrNull()!!,
            )
        }
    }

    /** `emitStaffFirmwareTables` 参考全文。 */
    fun firmwareC(name: String): String =
        root.objectOrEmpty("firmwareC").get(name).asStringOrNull()
            ?: error("缺少 firmwareC[$name]")

    /** 固件 `musicFrequencies[128]`（Dart `_music` 生成器）参考表。 */
    fun frequencyTable(): List<Int> =
        root.arrayOrEmpty("frequencyTable").map { it.asIntOrNull()!! }

    /** 调试提示音 `DebugCues.step(index)` 的参考曲线。 */
    fun debugCueStep(step: Int): List<DebugCueNote> =
        root.objectOrEmpty("debugCues").objectOrEmpty("steps")
            .arrayOrEmpty(step.toString())
            .map { item ->
                val parts = item.asArrayOrNull()!!.items
                DebugCueNote(
                    frequencyHz = parts[0].asIntOrNull(),
                    durationMs = parts[1].asIntOrNull()!!,
                )
            }

    /** 调试提示音 WAV 的参考摘要。 */
    fun debugWav(step: Int): JsonObject =
        root.objectOrEmpty("debugWav").objectOrEmpty(step.toString())

    /** 音乐预览 WAV 的参考摘要。 */
    fun musicWav(name: String): JsonObject = root.objectOrEmpty("musicWav").objectOrEmpty(name)

    /** 十六进制 SHA-256 摘要。 */
    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 参考对象里的整型数组。 */
    fun intList(objectValue: JsonObject, key: String): List<Int> =
        objectValue.arrayOrEmpty(key).map { it.asIntOrNull()!! }
}

/** 调号拼写参考项（[DartMusicReference.spellings] 的元素）。 */
internal data class SpellingReference(
    val name: String,
    val trebleStep: Int,
    val bassStep: Int,
    val trebleLedger: Int,
)

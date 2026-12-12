package asia.pieblock.toolchain

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** 编译器种类；`wireName` 与 Dart `CompilerKind.name` 逐字一致，用于构建指纹。 */
enum class CompilerKind(val wireName: String) {
    Sdcc("sdcc"),
    Keil("keil"),
    ;

    companion object {
        fun fromWireName(value: String): CompilerKind =
            entries.firstOrNull { it.wireName == value }
                ?: throw IllegalArgumentException("未知编译器类型：$value")
    }
}

/**
 * 工程类型。
 *
 * 与 Dart 版 `pieblock_core` 的 `ProjectKind`（`infantry/engineer/debug/music`）
 * 同名同序；`toolchain` 模块按架构约定不依赖其它模块，集成时按 [wireName] 互转即可
 * （见 README「与 core-model 的衔接」）。
 */
enum class ProjectKind(val wireName: String) {
    Infantry("infantry"),
    Engineer("engineer"),
    Debug("debug"),
    Music("music"),
    ;

    companion object {
        fun fromWireName(value: String): ProjectKind =
            entries.firstOrNull { it.wireName == value }
                ?: throw IllegalArgumentException("未知工程类型：$value")
    }
}

enum class BuildStage {
    Preparing,
    Compiling,
    Linking,
    Validating,
    Done,
}

enum class BuildEventLevel {
    Info,
    Warning,
    Error,
}

/** 一次构建请求。 */
data class BuildRequest(
    val projectKind: ProjectKind,
    val sourceCode: String,
    val compiler: CompilerKind,
    val compilerFingerprint: String,
    val keilRoot: String? = null,
) {
    /** 便捷构造：用 Dart 侧枚举名（`infantry` 等）指定工程类型。 */
    constructor(
        projectKindName: String,
        sourceCode: String,
        compiler: CompilerKind,
        compilerFingerprint: String,
        keilRoot: String? = null,
    ) : this(
        projectKind = ProjectKind.fromWireName(projectKindName),
        sourceCode = sourceCode,
        compiler = compiler,
        compilerFingerprint = compilerFingerprint,
        keilRoot = keilRoot,
    )
}

/** 一条构建进度事件。 */
data class BuildEvent(
    val stage: BuildStage,
    val message: String,
    val level: BuildEventLevel = BuildEventLevel.Info,
    val current: Int? = null,
    val total: Int? = null,
)

/** 构建指纹：缓存键（`value`）与源码哈希（`sourceHash`）。 */
data class BuildFingerprint(
    val value: String,
    val sourceHash: String,
)

/** 构建产物元数据；JSON 字段名与 Dart/Flutter 版一致，可互相读取。 */
data class BuildArtifact(
    val hexPath: String,
    val hexSha256: String,
    val fingerprint: String,
    val sourceSha256: String,
    val compiler: CompilerKind,
    val compilerFingerprint: String,
    val templateVersion: String,
    val builtAt: Instant,
    val byteCount: Int,
    val warningCount: Int,
    val lastFlashedAt: Instant? = null,
) {
    /** 只更新最近烧录时间；其它字段原样保留（Dart `copyWith(lastFlashedAt)`）。 */
    fun withLastFlashedAt(lastFlashedAt: Instant?): BuildArtifact =
        copy(lastFlashedAt = lastFlashedAt ?: this.lastFlashedAt)

    fun toJson(): Map<String, Any?> {
        val json = LinkedHashMap<String, Any?>()
        json["hex_path"] = hexPath
        json["hex_sha256"] = hexSha256
        json["fingerprint"] = fingerprint
        json["source_sha256"] = sourceSha256
        json["compiler"] = compiler.wireName
        json["compiler_fingerprint"] = compilerFingerprint
        json["template_version"] = templateVersion
        json["built_at"] = builtAt.toString()
        json["byte_count"] = byteCount.toLong()
        json["warning_count"] = warningCount.toLong()
        lastFlashedAt?.let { json["last_flashed_at"] = it.toString() }
        return json
    }

    companion object {
        fun fromJson(json: Map<String, Any?>): BuildArtifact {
            val context = "构建产物元数据"
            val lastFlashed = json.optionalString("last_flashed_at")?.let(::parseIsoInstant)
            return BuildArtifact(
                hexPath = json.requiredString("hex_path", context),
                hexSha256 = json.requiredString("hex_sha256", context),
                fingerprint = json.requiredString("fingerprint", context),
                sourceSha256 = json.requiredString("source_sha256", context),
                compiler = CompilerKind.fromWireName(json.requiredString("compiler", context)),
                compilerFingerprint = json.requiredString("compiler_fingerprint", context),
                templateVersion = json.requiredString("template_version", context),
                builtAt = parseIsoInstant(json.requiredString("built_at", context)),
                byteCount = json.requiredLong("byte_count", context).toInt(),
                warningCount = json.requiredLong("warning_count", context).toInt(),
                lastFlashedAt = lastFlashed,
            )
        }
    }
}

/** 一次构建的结果。 */
data class BuildResult(
    val success: Boolean,
    val log: String,
    val artifact: BuildArtifact? = null,
    val exitCode: Int? = null,
    val canceled: Boolean = false,
    val licenseFailure: Boolean = false,
    /** 链接后产出的列表文件（`main_<序号>.rst`）原文；失败/取消/Keil 路径为 null。 */
    val listing: String? = null,
)

/**
 * 异步构建句柄（对应 Dart `BuildOperation`）。
 *
 * Dart 版通过 `Stream<BuildEvent>` 推送事件、`Future<BuildResult>` 取结果；Kotlin
 * 不引入协程依赖，事件由 [FirmwareBuilder.start] 的 `onEvent` 回调（构建线程）推送，
 * 结果用 [await] 取出。
 */
class BuildOperation internal constructor(
    private val future: java.util.concurrent.CompletableFuture<BuildResult>,
    private val cancelAction: () -> Unit,
) {
    /** 阻塞等待构建结束；构建线程内抛出异常时原样重抛。 */
    fun await(): BuildResult = try {
        future.get()
    } catch (error: java.util.concurrent.ExecutionException) {
        throw (error.cause ?: error)
    }

    /** 最多等待 [timeoutMillis] 毫秒；超时返回 null（构建仍会在后台结束）。 */
    fun await(timeoutMillis: Long): BuildResult? = try {
        future.get(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
    } catch (_: java.util.concurrent.TimeoutException) {
        null
    } catch (error: java.util.concurrent.ExecutionException) {
        throw (error.cause ?: error)
    }

    fun cancel() = cancelAction()

    val isDone: Boolean get() = future.isDone
}

/** 宽松解析 ISO-8601 时间：`Z` / 偏移量 / 无时区（按 UTC）均接受。 */
internal fun parseIsoInstant(text: String): Instant {
    val trimmed = text.trim()
    return try {
        Instant.parse(trimmed)
    } catch (_: Exception) {
        try {
            OffsetDateTime.parse(trimmed).toInstant()
        } catch (_: Exception) {
            val local = LocalDateTime.parse(trimmed.replace(' ', 'T').removeSuffix("Z"))
            local.toInstant(ZoneOffset.UTC)
        }
    }
}

package asia.pieblock.core.model

/** 工程配置的公共接口；按 [kind] 区分四类工程。 */
sealed interface ProjectConfig {
    val kind: ProjectKind

    fun toJson(): JsonObject
}

/** 机器人工程（步兵/工程）共用的遥控器 + 底盘配置。 */
sealed interface RobotConfig : ProjectConfig {
    val remote: RemoteConfig

    val chassis: ChassisConfig
}

/** 向导进度：稳定步骤 ID 与已访问步骤（对齐 Dart `GuideProgress`）。 */
data class GuideProgress(
    val currentStepId: String,
    val visitedStepIds: List<String>,
) {
    fun toJson(): JsonObject = jsonObject {
        put("current_step_id", currentStepId)
        putArray("visited_step_ids", visitedStepIds.map(::JsonString))
    }

    companion object {
        /** 新建工程的向导进度：第一步即当前步骤且已访问。 */
        fun initial(kind: ProjectKind = ProjectKind.Infantry): GuideProgress {
            val first = kind.firstStepId
            return GuideProgress(first, listOf(first))
        }

        /**
         * 宽松解析：缺失/非列表的 `visited_step_ids` 回退为「只访问第一步」，
         * 空列表原样保留（与 Dart `as List? ?? [first]` 一致）。
         */
        fun fromJson(json: JsonObject, kind: ProjectKind = ProjectKind.Infantry): GuideProgress {
            val first = kind.firstStepId
            val currentStepId = json.dartStringOrNull("current_step_id") ?: first
            val visited = when (val raw = json["visited_step_ids"]) {
                null, JsonNull -> listOf(first)
                is JsonArray -> raw.items.map { it.dartToString() ?: "null" }
                else -> listOf(first)
            }
            return GuideProgress(currentStepId, visited)
        }
    }
}

/**
 * `.pieproj` 工程文档（对齐 Dart `ProjectDocument`）。
 *
 * 读取 17–23 的存档并迁移到当前内存模型；[toJson] 写出的是当前格式 23 的规范文本，
 * 与 Dart `JsonEncoder.withIndent('  ')` 逐字节一致（不含末尾换行）。
 * 保存文件时用 [toFileText]（末尾带 `\n`，与 `ProjectRepository.save` 一致）。
 */
data class ProjectDocument(
    val kind: ProjectKind,
    val createdAt: String,
    val updatedAt: String,
    val config: ProjectConfig,
    val guideProgress: GuideProgress,
    /**
     * 读取时存档的 `format_version`；仅运行时使用，不写回文件。
     * 控制器据此判断打开的是否为需要自动升级的旧档。
     */
    val sourceFormatVersion: Int = CURRENT_FORMAT_VERSION,
) {
    /** 复制文档：替换配置/向导进度并刷新更新时间（Dart `copyWith` 语义）。 */
    fun copyWith(
        config: ProjectConfig? = null,
        guideProgress: GuideProgress? = null,
    ): ProjectDocument = copy(
        config = config ?: this.config,
        guideProgress = guideProgress ?: this.guideProgress,
        updatedAt = nowIso8601(),
    )

    /** 是否需要把旧格式自动升级并写回（Dart 控制器打开旧档时据此重存）。 */
    fun needsMigration(): Boolean = sourceFormatVersion != CURRENT_FORMAT_VERSION

    /** 标记为当前格式（写回时 `format_version` 永远是 [CURRENT_FORMAT_VERSION]）。 */
    fun migratedToCurrentFormat(): ProjectDocument =
        if (!needsMigration()) this else copy(sourceFormatVersion = CURRENT_FORMAT_VERSION)

    /** 与 Dart `ProjectDocument.toJson()` 等价的结构化 JSON（键序即写出顺序）。 */
    fun toJsonValue(): JsonObject = jsonObject {
        put("format_version", CURRENT_FORMAT_VERSION)
        put("project_kind", kind)
        put("created_at", createdAt)
        put("updated_at", updatedAt)
        put("guide_progress", guideProgress.toJson())
        put("config", config.toJson())
    }

    /**
     * 当前格式 23 的规范保存文本（2 空格缩进、UTF-8、**不含**末尾换行）。
     *
     * 与 Dart 侧 golden 的口径一致：`JsonEncoder.withIndent('  ').convert(toJson())`。
     */
    fun toJson(): String = JsonWriter.write(toJsonValue())

    /** 写文件用的文本：规范文本 + 末尾换行（对齐 `ProjectRepository.save`）。 */
    fun toFileText(): String = toJson() + "\n"

    /** 按配置类型额外提供的便捷访问器（与 `config.kind` 一致性由构造方保证）。 */
    val infantryConfig: InfantryConfig?
        get() = config as? InfantryConfig

    val engineerConfig: EngineerConfig?
        get() = config as? EngineerConfig

    val debugConfig: DebugConfig?
        get() = config as? DebugConfig

    val musicConfig: MusicConfig?
        get() = config as? MusicConfig

    companion object {
        /**
         * 新建工程：使用四类工程的构造函数默认值（不是模板文件内容）。
         *
         * @param timestamp 创建/更新时间戳；缺省当前 UTC 时间。
         */
        fun create(kind: ProjectKind, timestamp: String = nowIso8601()): ProjectDocument =
            ProjectDocument(
                kind = kind,
                createdAt = timestamp,
                updatedAt = timestamp,
                config = defaultConfig(kind),
                guideProgress = GuideProgress.initial(kind),
            )

        /** 四类工程的默认配置（构造函数默认值）。 */
        fun defaultConfig(kind: ProjectKind): ProjectConfig = when (kind) {
            ProjectKind.Infantry -> InfantryConfig()
            ProjectKind.Engineer -> EngineerConfig()
            ProjectKind.Debug -> DebugConfig()
            ProjectKind.Music -> MusicConfig()
        }

        /**
         * 读取 `.pieproj` 文本并迁移到当前内存模型（格式 17–23 可读）。
         *
         * @throws ProjectFormatException JSON 非法、根节点不是对象、版本不在支持区间。
         */
        fun fromJson(
            text: String,
            oldestSupportedFormatVersion: Int = OLDEST_SUPPORTED_FORMAT_VERSION,
        ): ProjectDocument = fromJson(JsonParser.parseObject(text), oldestSupportedFormatVersion)

        /**
         * 从已解析的 JSON 对象读取（供 golden / 提案 / CLI 复用）。
         *
         * 版本门禁文案与 Dart 逐字一致；结构字段宽松解析（数值截断、枚举未知回退、
         * 缺失 map/list 视为空），旧格式的迁移在各类 `fromJson` 里完成。
         */
        fun fromJson(
            json: JsonObject,
            oldestSupportedFormatVersion: Int = OLDEST_SUPPORTED_FORMAT_VERSION,
        ): ProjectDocument {
            // 正式发布后：旧格式必须能读入，新格式给出明确的升级提示。
            val version = json.intOrNull("format_version")
            if (version == null || version < oldestSupportedFormatVersion) {
                throw ProjectFormatException(
                    "工程格式版本 ${version ?: "缺失"} 过旧，请使用 PIE-Block 1.7 或更新版本打开" +
                        "（本版本支持 $oldestSupportedFormatVersion–$CURRENT_FORMAT_VERSION）",
                )
            }
            if (version > CURRENT_FORMAT_VERSION) {
                throw ProjectFormatException(
                    "工程由更新版本的 PIE-Block 创建（格式 $version），请升级后再打开" +
                        "（本版本支持 $oldestSupportedFormatVersion–$CURRENT_FORMAT_VERSION）",
                )
            }
            // 17 → 18：仅新增可选的 modes[].action_tables，缺省为空表。
            // 18 → 19：动作/调试测试项方向折叠进参数/数值正负（在各类 fromJson 内完成）。
            // 19 → 20：仅新增可选的 pwm.pin_notes，缺省为空。
            // 20 → 21：移除 name，读入时忽略，项目名称由调用方从文件名派生。
            // 21 → 22：动作表 wrap 缺省 true。
            // 22 → 23：灵敏度字段缺省 100。
            val kind = ProjectKind.fromWireOr(json.dartStringOrNull("project_kind"), ProjectKind.Infantry)
            // Dart：`DateTime.tryParse(...) ?? now`（缺失/非法时间戳都回退到同一个 now）。
            val now = nowIso8601()
            val createdAt = normalizeTimestamp(json.dartStringOrNull("created_at")) ?: now
            val updatedAt = normalizeTimestamp(json.dartStringOrNull("updated_at")) ?: now
            val guideProgress = GuideProgress.fromJson(json.objectOrEmpty("guide_progress"), kind)
            val configJson = json.objectOrEmpty("config")
            val config: ProjectConfig = when (kind) {
                ProjectKind.Infantry -> InfantryConfig.fromJson(configJson)
                ProjectKind.Engineer -> EngineerConfig.fromJson(configJson)
                ProjectKind.Debug -> DebugConfig.fromJson(configJson)
                ProjectKind.Music -> MusicConfig.fromJson(configJson)
            }
            return ProjectDocument(
                kind = kind,
                createdAt = createdAt,
                updatedAt = updatedAt,
                config = config,
                guideProgress = guideProgress,
                sourceFormatVersion = version,
            )
        }

        /**
         * Dart `DateTime.tryParse(raw) ?? DateTime.now()` 的时间戳规范化：
         * 带 `Z`/偏移的时间换算成 UTC 的 `toIso8601String()` 形态；无时区的时间保持
         * 原墙钟时间（Dart 会按本地时间解析并写出不带 `Z` 的形态）；无法解析返回
         * `null`，由调用方回退到当前时间。
         */
        internal fun normalizeTimestamp(raw: String?): String? {
            if (raw.isNullOrEmpty()) return null
            return tryDartIso8601(raw)
        }
    }
}

/** 解析 ISO-8601 时间为 Dart `toIso8601String()` 形态；失败返回 `null`。 */
private fun tryDartIso8601(raw: String): String? {
    try {
        return formatIso8601(java.time.Instant.parse(raw))
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return formatIso8601(java.time.OffsetDateTime.parse(raw).toInstant())
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return formatLocalIso8601(java.time.LocalDateTime.parse(raw))
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return formatLocalIso8601(java.time.LocalDate.parse(raw).atStartOfDay())
    } catch (_: Exception) {
        return null
    }
}

/**
 * 供 golden 对拍复用的包装：`{source, kind, sourceFormatVersion, document}`。
 * 与 `tui/parity/golden/model` 下各 json 快照的结构一致。
 */
fun goldenWrapper(source: String, document: ProjectDocument): JsonObject = jsonObject {
    put("source", source)
    put("kind", document.kind)
    put("sourceFormatVersion", document.sourceFormatVersion)
    put("document", document.toJsonValue())
}

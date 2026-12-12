package asia.pieblock.core.model

import java.nio.file.Files
import java.nio.file.Path

/**
 * 新建项目时可选的模板工程（对齐 Dart `ProjectTemplates`）。
 *
 * 模板内容就是与正式项目完全同格式的 `.pieproj` 文件（`assets/templates/<kind>.pieproj`），
 * 用真实项目文件而不是代码常量，格式一升级模板忘记重存会被测试直接拦下。
 *
 * [baseDir] 可注入（默认从进程工作目录向上查找仓库根），[loader] 可注入以便测试
 * 不依赖文件系统（等价于 Dart 侧注入 `rootBundle.loadString`）。
 */
class ProjectTemplates(
    private val baseDir: Path = defaultRepoRoot(),
    private val loader: ((assetPath: String) -> String)? = null,
) {
    /** 按系统文件路径读取模板文本（[loader] 优先）。 */
    fun loadText(kind: ProjectKind): String {
        val assetPath = assetPath(kind)
        loader?.let { return it(assetPath) }
        val file = baseDir.resolve(assetPath)
        return Files.readString(file, Charsets.UTF_8)
    }

    /** 读取并解析模板工程（类型与所选 [kind] 不一致时报错，避免「kind 说步兵、config 是工程」）。 */
    fun load(kind: ProjectKind): ProjectDocument {
        val json = try {
            JsonParser.parse(loadText(kind))
        } catch (error: ProjectFormatException) {
            throw ProjectFormatException("模板文件不是有效的 JSON：${error.message}", error)
        }
        val jsonObject = json.asObjectOrNull()
            ?: throw ProjectFormatException("模板文件不是有效的 JSON 对象")
        val document = ProjectDocument.fromJson(jsonObject)
        if (document.kind != kind) {
            throw IllegalStateException("模板类型与所选项目类型不一致")
        }
        return document
    }

    /** 返回 [kind] 对应的模板配置（新建工程时可作为 `config` 直接使用）。 */
    fun config(kind: ProjectKind): ProjectConfig = load(kind).config

    companion object {
        /** 模板资源相对仓库根的路径（与 Dart `ProjectTemplates.assetFor` 一致）。 */
        fun assetPath(kind: ProjectKind): String = "assets/templates/${kind.wireName}.pieproj"

        /** 四类工程的默认文档（`ProjectDocument.create`，不读模板文件）。 */
        fun defaultDocument(kind: ProjectKind, timestamp: String = nowIso8601()): ProjectDocument =
            ProjectDocument.create(kind, timestamp)

        /** 四类工程的默认配置（构造函数默认值）。 */
        fun defaultConfig(kind: ProjectKind): ProjectConfig = ProjectDocument.defaultConfig(kind)

        /**
         * 默认仓库根：可由 `PIEBLOCK_REPO_ROOT` 环境变量 / `pieblock.repoRoot` 系统属性
         * 指定；否则从 `user.dir` 向上查找包含 `packages/pieblock_core` 与 `assets/templates`
         * 的目录（开发期在仓库根或 `pieblock-compose` 内运行都能找到）。
         */
        fun defaultRepoRoot(): Path {
            System.getenv("PIEBLOCK_REPO_ROOT")?.let { configured ->
                val candidate = Path.of(configured).toAbsolutePath()
                if (isRepoRoot(candidate)) return candidate
            }
            System.getProperty("pieblock.repoRoot")?.let { configured ->
                val candidate = Path.of(configured).toAbsolutePath()
                if (isRepoRoot(candidate)) return candidate
            }
            var directory: Path? = Path.of(System.getProperty("user.dir")).toAbsolutePath()
            repeat(8) {
                val current = directory ?: return@repeat
                if (isRepoRoot(current)) return current
                directory = current.parent
            }
            return Path.of(System.getProperty("user.dir")).toAbsolutePath()
        }

        /** 目录是否是仓库根（同时具备 Flutter 包与模板资源）。 */
        fun isRepoRoot(directory: Path): Boolean =
            Files.isDirectory(directory.resolve("packages/pieblock_core")) &&
                Files.isDirectory(directory.resolve("assets/templates"))
    }
}

package asia.pieblock.app.platform

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.dartStringOrNull
import asia.pieblock.core.model.jsonObject
import java.nio.file.Path

/**
 * 首页「最近工程」里的一条记录（对齐 Flutter `lib/src/recent_project.dart`）。
 *
 * 只记路径也足以打开工程，但首页要按类型显示图标，所以创建/打开工程时把文件里的
 * [ProjectKind] 一并记下来。旧版设置只存路径字符串，此时 [kind] 为空，由加载设置
 * 的一方补读工程文件后回写；补读失败的条目继续显示通用图标，不影响打开。
 */
data class RecentProject(
    val path: String,
    val kind: ProjectKind? = null,
) {
    /** 补全类型后返回新记录。 */
    fun withKind(kind: ProjectKind?): RecentProject =
        if (this.kind == kind) this else copy(kind = kind)

    /** 展示名（文件名去掉 `.pieproj` 后缀）。 */
    val displayName: String
        get() = ProjectFiles.displayName(ProjectFiles.parsePathOrNull(path))

    /** 写回设置的 JSON 形式：类型未知时不写 `kind`，留待下次加载补读。 */
    fun toJson(): JsonObject = jsonObject {
        put("path", path)
        putIfNotNull("kind", kind?.wireName)
    }

    companion object {
        /**
         * 解析设置里的一条 `recent` 记录：新格式是 `{path, kind}` 对象，旧格式是纯路径
         * 字符串。无法识别或路径为空时返回 `null`，由调用方丢弃。
         */
        fun fromJson(value: JsonValue?): RecentProject? = when (value) {
            is JsonString -> value.value.trim().takeIf { it.isNotEmpty() }?.let { RecentProject(it) }
            is JsonObject -> {
                val path = value.dartStringOrNull("path")?.trim().orEmpty()
                if (path.isEmpty()) {
                    null
                } else {
                    RecentProject(path, ProjectKind.fromWire(value.dartStringOrNull("kind")))
                }
            }

            else -> null
        }

        /** 由路径与类型构造；路径按绝对路径规范化。 */
        fun of(path: Path, kind: ProjectKind? = null): RecentProject =
            RecentProject(path.toAbsolutePath().normalize().toString(), kind)
    }
}

/**
 * 最近工程列表的纯逻辑：去重、置顶、上限与合并（对齐 Flutter `controller.dart`）。
 *
 * 列表最多保留 [MAX_ENTRIES] 条，最近打开/新建的排在最前面；路径是唯一键。
 */
object RecentProjects {
    /** 首页最多展示的最近工程条数（与 Flutter `_adopt` 的 `.take(8)` 一致）。 */
    const val MAX_ENTRIES: Int = 8

    /** 新建/打开工程后，把它置顶并裁到上限。 */
    fun adopt(
        current: List<RecentProject>,
        path: Path,
        kind: ProjectKind?,
    ): List<RecentProject> {
        val entry = RecentProject.of(path, kind)
        // 与 Flutter `_adopt` 一致：新条目排在前面，旧列表里同路径的条目被替换（类型刷新）。
        val rest = current.filterNot { it.path == entry.path }
        return (listOf(entry) + rest).take(MAX_ENTRIES)
    }

    /** 从最近工程里移除指定路径（只移除记录，不删除磁盘文件）。 */
    fun remove(current: List<RecentProject>, path: String): List<RecentProject> =
        current.filterNot { it.path == path }

    /** 按路径去重合并两组列表：[current] 在前的条目优先。 */
    fun merge(
        current: List<RecentProject>,
        loaded: List<RecentProject>,
    ): List<RecentProject> {
        val seen = LinkedHashSet<String>()
        return (current + loaded).filter { seen.add(it.path) }.take(MAX_ENTRIES)
    }

    /**
     * 过滤掉已经不在磁盘上的工程（Flutter 加载设置时逐个确认）；保留类型未知的条目。
     *
     * @param exists 路径存在性判定（生产环境注入 `Files::isRegularFile`，测试可替换）。
     */
    fun filterMissing(
        current: List<RecentProject>,
        exists: (String) -> Boolean,
    ): List<RecentProject> = current.filter { entry ->
        val path = ProjectFiles.parsePathOrNull(entry.path) ?: return@filter false
        exists(path.toString())
    }.take(MAX_ENTRIES)
}

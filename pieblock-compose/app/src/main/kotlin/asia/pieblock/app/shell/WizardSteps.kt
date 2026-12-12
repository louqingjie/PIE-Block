package asia.pieblock.app.shell

import asia.pieblock.core.model.GuideProgress
import asia.pieblock.core.model.GuideStep
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind

/**
 * 向导步骤的纯逻辑：步骤列表来自 core-model [ProjectKind.steps]（稳定 ID + 中文标题），
 * 外壳只负责把「存档里的步骤 ID」换算成下标，供步骤栏/页面切换使用。
 *
 * 后续 wizard 任务可以直接复用这些函数，不用再复制一份四类工程的步骤表。
 * 全部是纯函数，不依赖 Compose / 文件系统，单元测试见 `shell/WizardStepsTest`。
 */
object WizardSteps {
    /** 某类工程的步骤列表。 */
    fun steps(kind: ProjectKind): List<GuideStep> = kind.steps

    /** 某类工程的步骤稳定 ID 列表。 */
    fun ids(kind: ProjectKind): List<String> = kind.steps.map { it.id }

    /** 某类工程的步骤数量。 */
    fun count(kind: ProjectKind): Int = kind.steps.size

    /** 步骤 ID → 下标；未知 ID 返回 `-1`。 */
    fun indexOf(kind: ProjectKind, stepId: String): Int =
        kind.steps.indexOfFirst { it.id == stepId }

    /** 下标 → 步骤（越界返回 `null`）。 */
    fun stepAt(kind: ProjectKind, index: Int): GuideStep? =
        kind.steps.getOrNull(index)

    /** 下标 → 步骤 ID（越界返回 `null`）。 */
    fun stepId(kind: ProjectKind, index: Int): String? =
        kind.steps.getOrNull(index)?.id

    /** 下标 → 步骤标题（越界返回空串）。 */
    fun label(kind: ProjectKind, index: Int): String =
        kind.steps.getOrNull(index)?.label.orEmpty()

    /** 「检查与摘要」步骤下标（四类工程都有该步骤）。 */
    fun reviewIndex(kind: ProjectKind): Int = indexOf(kind, "review")

    /** 「生成代码」步骤下标。 */
    fun codeIndex(kind: ProjectKind): Int = indexOf(kind, "code")

    /** 「烧录」步骤下标。 */
    fun deployIndex(kind: ProjectKind): Int = indexOf(kind, "deploy")

    /**
     * 打开工程时的初始步骤下标：取存档里的 `current_step_id`；未知 ID 回退第一步
     * （对齐 Flutter `_adopt` 的 `current < 0 ? 0 : current`）。
     */
    fun initialIndex(document: ProjectDocument): Int =
        indexOf(document.kind, document.guideProgress.currentStepId).coerceAtLeast(0)

    /**
     * 打开工程时允许跳到的最大步骤下标：取已访问步骤里的最大下标（未知 ID 忽略）；
     * 一个都没有时回退第一步（对齐 Flutter `_adopt` 的 `visited.isEmpty ? 0 : max`）。
     */
    fun maxVisitedIndex(document: ProjectDocument): Int {
        val kind = document.kind
        val indexes = document.guideProgress.visitedStepIds.mapNotNull { id ->
            indexOf(kind, id).takeIf { it >= 0 }
        }
        return indexes.maxOrNull()?.coerceAtLeast(0) ?: 0
    }

    /**
     * 生成新的向导进度：保留原已访问步骤，补进 `0..[maxVisitedIndex]` 与当前步骤，
     * 并按步骤表顺序排列（对齐 Flutter `_persistProgress` 的集合构造方式）。
     *
     * @param currentIndex 当前步骤下标（自动夹到合法区间）。
     * @param maxVisitedIndex 已访问到的最大下标（自动夹到合法区间）。
     * @param previous 原有进度（保留其已访问步骤）。
     */
    fun progressFor(
        kind: ProjectKind,
        currentIndex: Int,
        maxVisitedIndex: Int,
        previous: GuideProgress,
    ): GuideProgress {
        val ids = ids(kind)
        if (ids.isEmpty()) return previous
        val current = currentIndex.coerceIn(0, ids.lastIndex)
        val maxVisited = maxVisitedIndex.coerceIn(0, ids.lastIndex)
        val visited = buildSet {
            previous.visitedStepIds.forEach { id -> if (id in ids) add(id) }
            for (index in 0..maxVisited) add(ids[index])
            add(ids[current])
        }
        return GuideProgress(
            currentStepId = ids[current],
            visitedStepIds = ids.filter { it in visited },
        )
    }

    /** 初始向导进度（新建工程用，等同 `GuideProgress.initial`）。 */
    fun initialProgress(kind: ProjectKind): GuideProgress = GuideProgress.initial(kind)
}

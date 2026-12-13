package asia.pieblock.app.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.AppPaths
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.app.platform.AutoSaveScheduler
import asia.pieblock.app.platform.ColorSourcePreference
import asia.pieblock.app.platform.MotionPreference
import asia.pieblock.app.platform.ProjectFileDialogs
import asia.pieblock.app.platform.ProjectFiles
import asia.pieblock.app.platform.RecentProject
import asia.pieblock.app.platform.RecentProjects
import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.platform.ThemePreference
import asia.pieblock.app.platform.ToolchainPaths
import asia.pieblock.app.platform.WindowSettings
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectFormatException
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ProjectRepository
import asia.pieblock.core.model.ProjectTemplates
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 设置写盘的防抖窗口（比自动保存更短：主题切换要及时落盘）。 */
private const val SETTINGS_SAVE_DEBOUNCE_MILLIS: Long = 250L

/**
 * 应用控制器：唯一的状态持有者与副作用入口。
 *
 * 职责（对齐 Flutter `AppController`）：
 * - 打开 / 新建 / 保存 / 另存 / 关闭 `.pieproj` 工程（保存固定写格式 23，原子替换）；
 * - 打开旧格式（17–22）时自动升级写回当前格式（格式 23）；
 * - 500ms 防抖自动保存（[AutoSaveScheduler]）；
 * - 最近工程与设置（主题/动效/工具链/窗口）持久化到 `<应用数据目录>/settings.json`；
 * - 路由切换与向导步骤推进（步骤表来自 core-model [ProjectKind.steps]）。
 *
 * 对外 API（后续 wizard/code/deploy/music/proposal 页面共用）：
 * - 只读：[state]（[AppState]），`stepIds`/`stepCount` 等步骤常量见 [WizardSteps]；
 * - 改工程：[updateConfig]、[updateDocument]、[goToStep]、[replaceDocument]；
 * - 文件：[openProject]、[createProject]、[saveNow]、[saveAs]、[closeProject]；
 * - 路由：[navigate]、[goHome]；提示：[showError]、[dismissError]、[showMessage]。
 *
 * 依赖可注入（[repository]/[templates]/[fileDialogs]/[settingsStore]/[ioDispatcher]）：
 * 生产用默认实现，测试可替换成内存存储，不需要启动窗口或文件对话框。
 *
 * @param scope 控制器协程作用域（UI 用 `rememberCoroutineScope()`，测试用 `runBlocking`）。
 */
class AppController(
    private val scope: CoroutineScope,
    private val repository: ProjectRepository = ProjectRepository(),
    val templates: ProjectTemplates = ProjectTemplates(),
    private val fileDialogs: ProjectFileDialogs = ProjectFileDialogs(),
    private val settingsStore: SettingsStore = SettingsStore(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** 启动时同步读取的设置（文件很小，读到之前窗口就拿它决定主题/窗口尺寸）。 */
    private val initialSettings: AppSettings = settingsStore.read() ?: AppSettings.DEFAULT

    /** 当前应用状态；页面只读，修改一律走本类方法。 */
    var state by mutableStateOf(AppState(settings = initialSettings))
        private set

    /** 500ms 防抖自动保存。 */
    private val autoSave = AutoSaveScheduler(scope) { saveNow() }

    /** 工程文件写盘串行化：自动保存、手动保存、另存为、旧档升级不会同时改同一个文件。 */
    private val projectWriteMutex = Mutex()

    /** 设置文件写盘串行化：防抖窗口内后触发的快照一定后写，不会被旧快照覆盖。 */
    private val settingsWriteMutex = Mutex()

    private var settingsWriteJob: Job? = null
    private var settingsTouched: Boolean = false
    private var dirty: Boolean = false

    /** 设置文件位置（设置页展示 / 支持排查用）。 */
    val settingsLocation: Path
        get() = settingsStore.file

    /**
     * 安装 CLI/AI 提案监听入口（后续 proposal 任务接入）。
     *
     * 外壳不解析提案内容：监听者在收到 `.proposed` 后自己解析、弹确认 UI，
     * 应用时调用 [replaceDocument] 或 [updateConfig] 写回工程。
     */
    fun installProposalListener(listener: ProposalListener) = ProposalBridge.install(listener)

    /** 是否有尚未写盘的修改（退出前同步保存时使用）。 */
    val hasUnsavedChanges: Boolean
        get() = dirty

    // ------------------------------------------------------------------
    // 启动与设置
    // ------------------------------------------------------------------

    /**
     * 启动后异步整理设置：确认最近工程文件仍在、为旧版「只有路径」的记录补读类型。
     *
     * 读不到设置/条目都静默跳过（对齐 Flutter `loadSettings` 的「尽力而为」）。
     * 用户在整理完成前改过设置时不覆盖（[settingsTouched]）。
     */
    suspend fun refreshSettings() {
        if (settingsTouched) return
        val loaded = withContext(ioDispatcher) { settingsStore.read() } ?: return
        if (settingsTouched) return
        val reconciled = reconcileRecentProjects(loaded.recentProjects)
        val recent = RecentProjects.merge(state.settings.recentProjects, reconciled)
        state = state.copy(settings = loaded.copy(recentProjects = recent))
        if (reconciled != loaded.recentProjects) {
            writeSettingsNow(loaded.copy(recentProjects = recent))
        }
    }

    /** 切换路由；需要工程的页面在没有工程时拒绝并给内联提示。 */
    fun navigate(route: AppRoute): Boolean {
        if (route.requiresProject && !state.hasProject) {
            showMessage("请先新建或打开一个工程")
            return false
        }
        state = state.copy(route = route, message = null)
        return true
    }

    /** 回到工作台（保留当前打开的工程，可在首页继续编辑）。 */
    fun goHome() {
        state = state.copy(route = AppRoute.Home, message = null)
    }

    /** 设置主题偏好（浅色/深色/跟随系统）。 */
    fun setTheme(preference: ThemePreference) {
        if (state.settings.theme == preference) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(theme = preference))
        persistSettingsSoon()
    }

    /** 循环切换主题（跟随系统 → 浅色 → 深色 → 跟随系统），首页/顶栏快捷按钮用。 */
    fun cycleTheme() = setTheme(state.settings.theme.next)

    /** 设置动效方案（表现型 / 标准型）。 */
    fun setMotion(preference: MotionPreference) {
        if (state.settings.motion == preference) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(motion = preference))
        persistSettingsSoon()
    }

    /** 设置动态配色来源（品牌 / 壁纸 / 系统色 / 自选）。 */
    fun setColorSource(source: ColorSourcePreference) {
        if (state.settings.colorSource == source) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(colorSource = source))
        persistSettingsSoon()
    }

    /** 设置 M3 动态色板风格（Expressive / TonalSpot / Fidelity / Content / Monochrome）。 */
    fun setColorStyle(style: asia.pieblock.ui.theme.DynamicSchemeStyle) {
        if (state.settings.colorStyle == style) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(colorStyle = style))
        persistSettingsSoon()
    }

    /** 设置自选种子色（0xAARRGGBB）。 */
    fun setColorSeed(argb: Int) {
        if (state.settings.colorSeedArgb == argb) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(colorSeedArgb = argb))
        persistSettingsSoon()
    }

    /** 设置动态配色对比度（-1.0…1.0，0 为标准）。 */
    fun setColorContrast(value: Double) {
        val next = value.coerceIn(-1.0, 1.0)
        if (state.settings.colorContrast == next) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(colorContrast = next))
        persistSettingsSoon()
    }

    /** 强制重新解析动态配色（壁纸变化或用户点「重新取色」）。 */
    fun refreshDynamicTheme() {
        state = state.copy(themeRevision = state.themeRevision + 1)
    }

    /** 更新工具链路径（占位设置，部署任务接入后消费）。 */
    fun setToolchain(toolchain: ToolchainPaths) {
        val normalized = toolchain.normalized()
        if (state.settings.toolchain == normalized) return
        settingsTouched = true
        state = state.copy(settings = state.settings.copy(toolchain = normalized))
        persistSettingsSoon()
    }

    /** 从最近工程列表移除一条记录（只改列表，不动磁盘文件）。 */
    fun removeRecent(project: RecentProject) {
        val next = RecentProjects.remove(state.settings.recentProjects, project.path)
        state = state.copy(settings = state.settings.copy(recentProjects = next))
        persistSettingsSoon()
    }

    /** 清空最近工程列表（同样不删除磁盘文件）。 */
    fun clearRecentProjects() {
        state = state.copy(settings = state.settings.copy(recentProjects = emptyList()))
        persistSettingsSoon()
    }

    /**
     * 把设置写入磁盘（同步，退出/关闭窗口时用，确保最后一次窗口尺寸不丢）。
     *
     * @param windowSettings 关闭时实测的窗口尺寸/位置。
     */
    fun shutdown(windowSettings: WindowSettings) {
        autoSave.cancel()
        settingsWriteJob?.cancel()
        val document = state.document
        val path = state.path
        if (document != null && path != null) {
            // 退出时同步写盘：写不进去也不能阻止退出，错误留给下次启动可见。
            runCatching { repository.save(path, document) }
        }
        val finalSettings = state.settings.copy(window = windowSettings.sanitized())
        runCatching {
            if (settingsWriteMutex.tryLock()) {
                try {
                    settingsStore.write(finalSettings)
                } finally {
                    settingsWriteMutex.unlock()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 文件对话框
    // ------------------------------------------------------------------

    /** 弹出打开对话框并返回选中的工程路径（取消返回 `null`）。 */
    suspend fun chooseOpenProjectPath(): Path? = fileDialogs.chooseOpenProject()

    /** 弹出另存对话框并返回目标路径（已补 `.pieproj`；取消返回 `null`）。 */
    suspend fun chooseSaveProjectPath(
        suggestedName: String,
        initialDirectory: Path? = state.path?.parent,
    ): Path? = fileDialogs.chooseSaveProject(suggestedName, initialDirectory = initialDirectory)

    /** 弹出目录选择对话框（工具链路径占位设置用）。 */
    suspend fun chooseDirectoryPath(
        title: String,
        initialDirectory: Path? = AppPaths.defaultProjectDirectory(),
    ): Path? = fileDialogs.chooseDirectory(title, initialDirectory)

    /** 打开工程对话框 → 打开选中的工程（供首页按钮直接调用）。 */
    fun openProjectFromDialog() {
        scope.launch {
            val path = runCatching { chooseOpenProjectPath() }.getOrElse { error ->
                showError("无法打开文件选择器", describe(error))
                null
            } ?: return@launch
            openProject(path)
        }
    }

    /** 另存工程对话框 → 写盘（供顶栏「另存为」菜单调用）。 */
    fun saveAsFromDialog() {
        val document = state.document ?: return
        scope.launch {
            val target = runCatching {
                chooseSaveProjectPath(state.projectName)
            }.getOrElse { error ->
                showError("无法打开文件选择器", describe(error))
                null
            } ?: return@launch
            saveAs(target)
        }
    }

    /** 在最近工程里打开一条记录（路径非法时给错误提示）。 */
    fun openProjectFromHistory(pathText: String) {
        val path = ProjectFiles.parsePathOrNull(pathText)
        if (path == null) {
            showError("无法打开工程", "工程路径无效：$pathText")
            return
        }
        scope.launch { openProject(path) }
    }

    /** UI 便捷入口：新建工程（异步执行，结果通过 [state]/错误对话框反馈）。 */
    fun createProjectFromUi(path: Path, kind: ProjectKind, useTemplate: Boolean = false) {
        scope.launch { createProject(path, kind, useTemplate) }
    }

    /** UI 便捷入口：立即保存（顶栏保存按钮 / Ctrl+S）。 */
    fun saveNowFromUi() {
        scope.launch { saveNow() }
    }

    // ------------------------------------------------------------------
    // 工程生命周期
    // ------------------------------------------------------------------

    /**
     * 读取并打开工程文件。
     *
     * - 格式 17–22 的旧存档在内存里迁移到格式 23，并**立即写回**升级后的文件；
     *   写回失败不阻止打开，只提示一条警告（对齐 Flutter `openProject`）。
     * - 格式过旧/过新、JSON 非法、文件不存在都弹错误对话框，并顺手把该条目从最近工程里移除。
     */
    suspend fun openProject(path: Path): Boolean {
        if (state.busy) return false
        state = state.copy(busy = true, message = null)
        try {
            val document = withContext(ioDispatcher) { repository.open(path) }
            var upgradeWarning: String? = null
            if (document.needsMigration()) {
                try {
                    withContext(ioDispatcher) {
                        projectWriteMutex.withLock { repository.save(path, document) }
                    }
                } catch (error: Exception) {
                    upgradeWarning = "工程已打开，但自动升级到格式 " +
                        "${asia.pieblock.core.model.CURRENT_FORMAT_VERSION} 失败：${describe(error)}"
                }
            }
            adoptDocument(document, path)
            if (upgradeWarning != null) showMessage(upgradeWarning)
            return true
        } catch (error: ProjectFormatException) {
            dropRecent(path)
            showError("无法打开工程", describe(error))
            return false
        } catch (error: Exception) {
            dropRecent(path)
            showError("无法打开工程", "读取工程文件失败：${describe(error)}")
            return false
        } finally {
            state = state.copy(busy = false)
        }
    }

    /**
     * 新建工程：四类默认文档（[ProjectDocument.create]）；[useTemplate] 为真时用
     * `assets/templates/<kind>.pieproj` 的 config 替换默认配置（时间戳/进度仍按本次创建）。
     *
     * @param path 目标文件路径；缺 `.pieproj` 时自动补。已存在的文件会被覆盖，
     *   所以 UI 侧必须先走「另存为」对话框确认位置。
     */
    suspend fun createProject(
        path: Path,
        kind: ProjectKind,
        useTemplate: Boolean = false,
    ): Boolean {
        val target = ProjectFiles.normalizeExtension(path)
        return try {
            val document = withContext(ioDispatcher) {
                var created = ProjectDocument.create(kind)
                if (useTemplate) {
                    // 模板只替换 config：时间戳和引导进度都按本次创建重新生成。
                    val config: ProjectConfig = templates.config(kind)
                    created = created.copyWith(config = config)
                }
                projectWriteMutex.withLock { repository.save(target, created) }
                created
            }
            adoptDocument(document, target)
            true
        } catch (error: Exception) {
            showError(
                "新建工程失败",
                if (useTemplate) "模板载入或写盘失败：${describe(error)}" else "写盘失败：${describe(error)}",
            )
            false
        }
    }

    /** 立即保存当前工程（手动保存 / 防抖到期 / 关闭工程前都会走这里）。 */
    suspend fun saveNow() {
        val document = state.document ?: return
        val path = state.path ?: return
        autoSave.cancel()
        state = state.copy(saveStatus = SaveStatus.Saving)
        try {
            withContext(ioDispatcher) {
                projectWriteMutex.withLock { repository.save(path, document) }
            }
            if (state.document === document) {
                dirty = false
                state = state.copy(saveStatus = SaveStatus.Saved, error = null)
            }
        } catch (error: Exception) {
            state = state.copy(
                saveStatus = SaveStatus.Failed,
                error = AppError("自动保存失败", describe(error)),
            )
        }
    }

    /** 另存为：写盘成功后把当前工程路径切到新文件，并更新最近工程。 */
    suspend fun saveAs(target: Path): Boolean {
        val document = state.document ?: return false
        val path = ProjectFiles.normalizeExtension(target)
        return try {
            withContext(ioDispatcher) {
                projectWriteMutex.withLock { repository.save(path, document) }
            }
            dirty = false
            val recent = RecentProjects.adopt(state.settings.recentProjects, path, document.kind)
            state = state.copy(
                path = path,
                saveStatus = SaveStatus.Saved,
                settings = state.settings.copy(recentProjects = recent),
                message = "已另存为 ${path.fileName}",
            )
            persistSettingsSoon()
            true
        } catch (error: Exception) {
            showError("另存为失败", describe(error))
            false
        }
    }

    /**
     * 关闭当前工程：先保存（含待触发的自动保存），再清空工程状态回到工作台。
     * 保存失败也允许关闭，错误已在 [state] 里提示过。
     */
    fun closeProject() {
        scope.launch {
            saveNow()
            autoSave.cancel()
            dirty = false
            state = state.copy(
                route = AppRoute.Home,
                document = null,
                path = null,
                stepIndex = 0,
                maxVisitedStep = 0,
                saveStatus = SaveStatus.Idle,
                message = null,
                error = null,
                busy = false,
            )
        }
    }

    // ------------------------------------------------------------------
    // 工程编辑（向导页面共用）
    // ------------------------------------------------------------------

    /**
     * 修改当前工程：`transform` 返回新文档后立即进入「正在保存」并安排 500ms 防抖自动保存。
     *
     * 后续向导页面用它改配置，例如：
     * `controller.updateDocument { it.copyWith(config = nextConfig) }`。
     */
    fun updateDocument(transform: (ProjectDocument) -> ProjectDocument) {
        val current = state.document ?: return
        val next = transform(current)
        if (next === current) return
        dirty = true
        state = state.copy(document = next, saveStatus = SaveStatus.Saving, message = null)
        autoSave.schedule()
    }

    /** 只替换工程配置（保留向导进度/时间戳等），最常用的编辑入口。 */
    fun updateConfig(config: ProjectConfig) = updateDocument { it.copyWith(config = config) }

    /**
     * 整体替换工程文档（AI 提案应用、外部导入等场景用）。
     *
     * 与 [updateConfig] 的差异：连 `guide_progress`/时间戳一起替换；仍会触发防抖自动保存。
     */
    fun replaceDocument(document: ProjectDocument) {
        if (state.document === document) return
        dirty = true
        state = state.copy(
            document = document,
            stepIndex = WizardSteps.initialIndex(document),
            maxVisitedStep = maxOf(state.maxVisitedStep, WizardSteps.maxVisitedIndex(document)),
            saveStatus = SaveStatus.Saving,
            message = null,
        )
        autoSave.schedule()
    }

    /**
     * 跳到向导步骤：更新内存进度并触发自动保存（存档里的 `guide_progress` 会一起写回）。
     *
     * 校验阻断（错误未修正不让前进）由 wizard 任务负责，这里只做边界检查。
     *
     * @return 目标下标合法且工程已打开时返回 `true`。
     */
    fun goToStep(target: Int): Boolean {
        val document = state.document ?: return false
        if (target !in 0 until WizardSteps.count(document.kind)) return false
        val maxVisited = maxOf(state.maxVisitedStep, target)
        val progress = WizardSteps.progressFor(document.kind, target, maxVisited, document.guideProgress)
        val nextDocument = document.copyWith(guideProgress = progress)
        dirty = true
        state = state.copy(
            document = nextDocument,
            stepIndex = target,
            maxVisitedStep = maxVisited,
            saveStatus = SaveStatus.Saving,
            message = null,
        )
        autoSave.schedule()
        return true
    }

    // ------------------------------------------------------------------
    // 提示
    // ------------------------------------------------------------------

    /** 顶部内联提示（不阻断操作）。 */
    fun showMessage(text: String) {
        state = state.copy(message = text)
    }

    /** 清除顶部内联提示。 */
    fun clearMessage() {
        state = state.copy(message = null)
    }

    /** 模态错误（由外壳弹错误对话框）。 */
    fun showError(title: String, message: String) {
        state = state.copy(error = AppError(title, message))
    }

    /** 关闭模态错误。 */
    fun dismissError() {
        state = state.copy(error = null)
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 采纳一份已读取/新建的文档：切到向导、更新最近工程、重置保存状态。 */
    private fun adoptDocument(document: ProjectDocument, path: Path) {
        val absolute = path.toAbsolutePath().normalize()
        val recent = RecentProjects.adopt(state.settings.recentProjects, absolute, document.kind)
        dirty = false
        state = state.copy(
            route = AppRoute.Wizard,
            document = document,
            path = absolute,
            stepIndex = WizardSteps.initialIndex(document),
            maxVisitedStep = WizardSteps.maxVisitedIndex(document),
            saveStatus = SaveStatus.Saved,
            message = null,
            error = null,
            settings = state.settings.copy(recentProjects = recent),
        )
        persistSettingsSoon()
    }

    /** 打开失败的条目从最近工程里移除（文件被删/格式不兼容时列表自动收敛）。 */
    private fun dropRecent(path: Path) {
        val absolute = path.toAbsolutePath().normalize().toString()
        val next = RecentProjects.remove(state.settings.recentProjects, absolute)
        if (next == state.settings.recentProjects) return
        state = state.copy(settings = state.settings.copy(recentProjects = next))
        persistSettingsSoon()
    }

    /** 整理最近工程：丢弃已不存在的文件，为旧数据补读类型（IO 在后台线程执行）。 */
    private suspend fun reconcileRecentProjects(
        recent: List<RecentProject>,
    ): List<RecentProject> = withContext(ioDispatcher) {
        recent.take(RecentProjects.MAX_ENTRIES).mapNotNull { entry ->
            val path = ProjectFiles.parsePathOrNull(entry.path) ?: return@mapNotNull null
            if (!Files.isRegularFile(path)) return@mapNotNull null
            if (entry.kind != null) {
                entry
            } else {
                // 旧版设置只存路径：补读一次工程文件把类型迁移进来。
                val kind = runCatching { repository.open(path).kind }.getOrNull()
                entry.copy(kind = kind)
            }
        }
    }

    /** 异步写设置：250ms 防抖，只写最新快照（原子替换，旧写不会覆盖新值）。 */
    private fun persistSettingsSoon() {
        settingsTouched = true
        settingsWriteJob?.cancel()
        settingsWriteJob = scope.launch {
            delay(SETTINGS_SAVE_DEBOUNCE_MILLIS)
            val snapshot = state.settings
            withContext(ioDispatcher) {
                settingsWriteMutex.withLock { settingsStore.write(snapshot) }
            }
        }
    }

    /** 直接写设置（启动整理迁移时用，与防抖写盘共用同一把串行锁）。 */
    private suspend fun writeSettingsNow(settings: AppSettings) {
        runCatching {
            withContext(ioDispatcher) {
                settingsWriteMutex.withLock { settingsStore.write(settings) }
            }
        }
    }

    /** 把异常变成用户能看懂的一句话（[ProjectFormatException] 的文案已经是人话）。 */
    private fun describe(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: error.toString()
}

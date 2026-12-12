package asia.pieblock.app.platform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 自动保存防抖窗口：最后一次编辑后静默 500ms 才写盘（与 Flutter 控制器一致）。 */
const val AUTO_SAVE_DEBOUNCE_MILLIS: Long = 500L

/**
 * 500ms 防抖自动保存调度器。
 *
 * 行为基准是 Flutter `AppController._scheduleSave`：每次修改都取消上一次待触发的
 * 保存，并在 [debounceMillis] 后执行一次 [save]。用户连续拖动滑块/键入时只会
 * 写一次盘，离开输入 500ms 后自动落盘。
 *
 * - [schedule]：标记一次修改（连续调用合并为一次保存）；
 * - [flush]：立即保存（手动 Ctrl+S、关闭工程、退出应用前调用），同时取消待触发任务；
 * - [cancel]：放弃待触发的保存（例如关闭工程后）。
 *
 * 时间注入故意保持简单：[scope] 由调用方提供（UI 用 `rememberCoroutineScope`，
 * 测试用 `runBlocking` 的 scope），这样调度器本身不持有线程。
 */
class AutoSaveScheduler(
    private val scope: CoroutineScope,
    private val debounceMillis: Long = AUTO_SAVE_DEBOUNCE_MILLIS,
    private val save: suspend () -> Unit,
) {
    private var pending: Job? = null

    /** 是否有待触发的保存。 */
    val isPending: Boolean
        get() = pending?.isActive == true

    /** 记录一次修改：取消上一次待触发的保存，重新开始 [debounceMillis] 计时。 */
    fun schedule() {
        pending?.cancel()
        pending = scope.launch {
            delay(debounceMillis)
            // 到期后先摘掉句柄再保存：saveNow 会调用 cancel()，不能取消正在执行的自己。
            pending = null
            save()
        }
    }

    /** 立即保存并取消待触发的任务（重复调用安全）。 */
    suspend fun flush() {
        pending?.cancel()
        pending = null
        save()
    }

    /** 放弃待触发的保存。 */
    fun cancel() {
        pending?.cancel()
        pending = null
    }
}

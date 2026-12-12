package asia.pieblock.app.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * 500ms 防抖自动保存的纯逻辑测试（真实计时，但窗口缩短到 60ms 保持测试快速）。
 *
 * 覆盖：连续编辑只写一次、手动 flush 立即写且取消待触发、cancel 放弃写盘、
 * 多轮编辑各自落盘。
 */
class AutoSaveSchedulerTest {
    @Test
    fun `burst of edits coalesces into a single save`() = runBlocking {
        var saves = 0
        val scheduler = AutoSaveScheduler(this, debounceMillis = 60) { saves += 1 }
        repeat(5) { scheduler.schedule() }
        delay(200)
        assertEquals(1, saves)
        assertFalse(scheduler.isPending)
    }

    @Test
    fun `flush saves immediately and cancels the debounce`() = runBlocking {
        var saves = 0
        val scheduler = AutoSaveScheduler(this, debounceMillis = 60) { saves += 1 }
        scheduler.schedule()
        scheduler.flush()
        assertEquals(1, saves)
        delay(150)
        assertEquals(1, saves)
    }

    @Test
    fun `cancel drops the pending save`() = runBlocking {
        var saves = 0
        val scheduler = AutoSaveScheduler(this, debounceMillis = 60) { saves += 1 }
        scheduler.schedule()
        scheduler.cancel()
        delay(150)
        assertEquals(0, saves)
        assertFalse(scheduler.isPending)
    }

    @Test
    fun `two separated edits each get saved`() = runBlocking {
        var saves = 0
        val scheduler = AutoSaveScheduler(this, debounceMillis = 60) { saves += 1 }
        scheduler.schedule()
        delay(150)
        assertEquals(1, saves)
        scheduler.schedule()
        delay(150)
        assertEquals(2, saves)
    }

    @Test
    fun `debounce window matches the product requirement`() {
        assertEquals(500L, AUTO_SAVE_DEBOUNCE_MILLIS)
    }
}

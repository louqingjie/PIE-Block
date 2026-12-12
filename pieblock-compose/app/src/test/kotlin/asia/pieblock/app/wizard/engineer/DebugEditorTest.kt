package asia.pieblock.app.wizard.engineer

import asia.pieblock.app.wizard.debug.DebugCueGuide
import asia.pieblock.app.wizard.debug.DebugEditor
import asia.pieblock.core.model.DEBUG_PINS
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.core.model.Friction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 调试测试序列的纯逻辑测试（文件仍放在 `wizard/engineer` 测试目录，遵守任务写盘范围）：
 * 十路引脚默认顺序、驱动类型/数值/时长字段语义、排序/复制、提示音步序描述。
 */
class DebugEditorTest {
    private val defaultConfig = DebugConfig()

    // ------------------------------------------------------------- 默认值与字段语义

    @Test
    fun `default debug config has ten fixed pins in document order`() {
        assertEquals(10, defaultConfig.tests.size)
        assertEquals(DEBUG_PINS, defaultConfig.tests.map { it.pin })
        assertTrue(defaultConfig.tests.all { !it.enabled })
        assertTrue(defaultConfig.tests.all { it.id == null })
        assertEquals(3000, defaultConfig.tests.first().durationMs)
    }

    @Test
    fun `drive choices depend on pin capability`() {
        assertEquals(listOf(DebugDriveType.Motor, DebugDriveType.Servo), DebugEditor.driveChoices("P60"))
        assertEquals(
            listOf(DebugDriveType.Motor, DebugDriveType.Servo, DebugDriveType.Friction),
            DebugEditor.driveChoices("P64"),
        )
        assertEquals(
            listOf(DebugDriveType.Motor, DebugDriveType.Servo, DebugDriveType.Friction),
            DebugEditor.driveChoices("P66"),
        )
        assertEquals(listOf(DebugDriveType.Servo), DebugEditor.driveChoices("MP03"))
        assertEquals(listOf(DebugDriveType.Servo), DebugEditor.driveChoices("MP74"))
    }

    @Test
    fun `value labels and signedness follow drive type`() {
        assertEquals("速度（带符号）", DebugEditor.valueLabel(DebugDriveType.Motor))
        assertEquals("角度（带符号）", DebugEditor.valueLabel(DebugDriveType.Servo))
        assertEquals("最大转速", DebugEditor.valueLabel(DebugDriveType.Friction))
        assertEquals("速度（带符号）", DebugEditor.valueLabel(null))
        assertEquals("duty", DebugEditor.valueSuffix(DebugDriveType.Friction))
        assertNull(DebugEditor.valueSuffix(DebugDriveType.Motor))
        assertFalse(DebugEditor.valueSigned(DebugDriveType.Friction))
        assertTrue(DebugEditor.valueSigned(DebugDriveType.Motor))
        assertFalse(DebugEditor.usesDuration(DebugDriveType.Friction))
        assertTrue(DebugEditor.usesDuration(DebugDriveType.Motor))
        assertTrue(DebugEditor.valueRangeHint(DebugDriveType.Friction)!!.contains("${Friction.MIN_MAX_DUTY}–${Friction.MAX_MAX_DUTY}"))
        assertTrue(DebugEditor.valueRangeHint(DebugDriveType.Servo)!!.contains("−90–90"))
    }

    @Test
    fun `item summary matches flutter wording`() {
        assertEquals("电机 5000", DebugEditor.itemSummary(DebugTestItem(pin = "P60", driveType = DebugDriveType.Motor, value = 5000)))
        assertEquals("舵机 45°", DebugEditor.itemSummary(DebugTestItem(pin = "MP03", driveType = DebugDriveType.Servo, value = 45)))
        assertEquals(
            "摩擦轮目标转速 700",
            DebugEditor.itemSummary(DebugTestItem(pin = "P64", driveType = DebugDriveType.Friction, value = 700)),
        )
        assertEquals("未选择驱动", DebugEditor.itemSummary(DebugTestItem(pin = "P60")))
    }

    // ------------------------------------------------------------- 编辑函数

    @Test
    fun `enable drive type value and duration edits only touch the target item`() {
        val config = defaultConfig
        val enabled = DebugEditor.withEnabled(config, 0, true)
        assertTrue(enabled.tests[0].enabled)
        assertFalse(enabled.tests[1].enabled)

        val drive = DebugEditor.withDriveType(enabled, 0, DebugDriveType.Motor)
        assertEquals(DebugDriveType.Motor, drive.tests[0].driveType)

        val value = DebugEditor.withValue(drive, 0, 5000)
        assertEquals(5000, value.tests[0].value)

        val duration = DebugEditor.withDurationMs(value, 0, 1500)
        assertEquals(1500, duration.tests[0].durationMs)

        // 越界下标不修改配置。
        assertSame(config, DebugEditor.withEnabled(config, 99, true))
        assertSame(config, DebugEditor.withValue(config, -1, 1))
    }

    @Test
    fun `duplicate inserts below source with a fresh id`() {
        val config = DebugConfig(
            tests = listOf(
                DebugTestItem(pin = "P60", enabled = true, driveType = DebugDriveType.Motor, value = 5000),
                DebugTestItem(pin = "P62"),
            ),
        )
        val duplicated = DebugEditor.duplicate(config, 0)
        assertEquals(3, duplicated.tests.size)
        assertEquals(listOf("P60", "P60", "P62"), duplicated.tests.map { it.pin })
        assertNull(duplicated.tests[0].id)
        assertNotNull(duplicated.tests[1].id)
        assertNotEquals(duplicated.tests[0].id, duplicated.tests[1].id)
        assertEquals(duplicated.tests[0].copy(id = duplicated.tests[1].id), duplicated.tests[1])
        assertSame(config, DebugEditor.duplicate(config, 9))
    }

    @Test
    fun `move up and down keep order and ignore boundary moves`() {
        val config = DebugConfig(
            tests = listOf(
                DebugTestItem(pin = "P60"),
                DebugTestItem(pin = "P62"),
                DebugTestItem(pin = "P64"),
            ),
        )
        assertEquals(listOf("P62", "P60", "P64"), DebugEditor.moveUp(config, 1).tests.map { it.pin })
        assertEquals(listOf("P60", "P64", "P62"), DebugEditor.moveDown(config, 1).tests.map { it.pin })
        assertSame(config, DebugEditor.moveUp(config, 0))
        assertSame(config, DebugEditor.moveDown(config, 2))
        assertSame(config, DebugEditor.move(config, 1, 1))
        assertSame(config, DebugEditor.move(config, 5, 0))
    }

    @Test
    fun `missing pins are appended without reordering existing tests`() {
        val partial = DebugConfig(tests = listOf(DebugTestItem(pin = "P60")))
        assertEquals(DEBUG_PINS.drop(1), DebugEditor.missingPins(partial))
        val completed = DebugEditor.withMissingPinsAppended(partial)
        assertEquals(DEBUG_PINS, completed.tests.map { it.pin })
        assertEquals("P60", completed.tests.first().pin)
        assertEquals(completed, DebugEditor.withMissingPinsAppended(completed))
        assertTrue(DebugEditor.missingPins(defaultConfig).isEmpty())
    }

    @Test
    fun `duplicated pins are reported`() {
        val config = DebugConfig(
            tests = listOf(
                DebugTestItem(pin = "P60"),
                DebugTestItem(pin = "P60"),
                DebugTestItem(pin = "P62"),
            ),
        )
        assertEquals(listOf("P60"), DebugEditor.duplicatedPins(config))
        assertTrue(DebugEditor.duplicatedPins(defaultConfig).isEmpty())
    }

    @Test
    fun `enabled count summaries follow sequence order`() {
        val config = DebugConfig(
            tests = listOf(
                DebugTestItem(pin = "P64", enabled = true, driveType = DebugDriveType.Friction, value = 800),
                DebugTestItem(pin = "P66", enabled = true, driveType = DebugDriveType.Friction, value = 700),
                DebugTestItem(pin = "P60"),
            ),
        )
        assertEquals(2, DebugEditor.enabledCount(config))
        assertEquals(listOf("P64", "P66"), DebugEditor.enabledTests(config).map { it.pin })
        assertEquals(
            listOf(
                "1. P64 · 摩擦轮目标转速 800",
                "2. P66 · 摩擦轮目标转速 700",
            ),
            DebugEditor.enabledSummaries(config),
        )
        assertEquals(0, DebugEditor.enabledCount(defaultConfig))
    }

    @Test
    fun `loop and friction ramp descriptions mention fixed semantics`() {
        assertTrue(DebugEditor.loopDescription().contains("循环"))
        assertTrue(DebugEditor.frictionRampDescription().contains("斜坡"))
        assertTrue(DebugEditor.frictionRampDescription().contains(Friction.LOW_DUTY_WARNING.toString()))
    }

    // ------------------------------------------------------------- 提示音

    @Test
    fun `cue guide zone and ascent count follow five-note motif`() {
        assertFalse(DebugCueGuide.isHighZone(1))
        assertFalse(DebugCueGuide.isHighZone(5))
        assertTrue(DebugCueGuide.isHighZone(6))
        assertTrue(DebugCueGuide.isHighZone(10))
        assertEquals(1, DebugCueGuide.ascentCount(1))
        assertEquals(5, DebugCueGuide.ascentCount(5))
        assertEquals(1, DebugCueGuide.ascentCount(6))
        assertEquals(5, DebugCueGuide.ascentCount(10))
        assertEquals(220, DebugCueGuide.durationMs(1))
        assertEquals(5 * 220 + 4 * 140, DebugCueGuide.durationMs(5))
        assertEquals(220, DebugCueGuide.durationMs(6))
        assertEquals(5 * 220 + 4 * 140, DebugCueGuide.durationMs(10))
    }

    @Test
    fun `cue guide clamps out-of-range indexes and describes zones`() {
        assertEquals(1, DebugCueGuide.ascentCount(0))
        assertEquals(1, DebugCueGuide.ascentCount(-3))
        assertEquals(5, DebugCueGuide.ascentCount(11))
        assertEquals(5, DebugCueGuide.ascentCount(99))
        assertFalse(DebugCueGuide.isHighZone(0))
        assertTrue(DebugCueGuide.isHighZone(11))
        assertTrue(DebugCueGuide.describe(1).contains("低音区"))
        assertTrue(DebugCueGuide.describe(6).contains("高音区"))
        assertTrue(DebugCueGuide.describe(3).contains("上行 3 声"))
        assertTrue(DebugCueGuide.auditionLabel(2).startsWith("第 2 项"))
    }
}

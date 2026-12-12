package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 工程文档的读取、版本门禁、17→23 逐项迁移与默认文档测试。 */
class ProjectDocumentTest {
    private fun hospitalInfantryJson(): String = """
        {
          "format_version": 23,
          "project_kind": "infantry",
          "created_at": "2026-01-01T00:00:00.000Z",
          "updated_at": "2026-01-01T00:00:00.000Z",
          "guide_progress": {"current_step_id": "remote", "visited_step_ids": ["remote"]},
          "config": {
            "remote": {"channel": 36, "deadzone": 100},
            "chassis": {"enabled": true, "normal_speed": 6000},
            "feeder_pin": "P60",
            "yaw": [{"drive": "servo", "pin": "MP74"}],
            "zero_enabled": true
          }
        }
    """.trimIndent()

    // ------------------------------------------------------------------ 版本门禁

    @Test
    fun rejectsMissingOldAndNewVersionsWithExactDartMessages() {
        val missing = assertFailsWith<ProjectFormatException> { ProjectDocument.fromJson("{}") }
        assertEquals(
            "工程格式版本 缺失 过旧，请使用 PIE-Block 1.7 或更新版本打开（本版本支持 17–23）",
            missing.message,
        )
        val tooOld = assertFailsWith<ProjectFormatException> {
            ProjectDocument.fromJson("""{"format_version":16}""")
        }
        assertEquals(
            "工程格式版本 16 过旧，请使用 PIE-Block 1.7 或更新版本打开（本版本支持 17–23）",
            tooOld.message,
        )
        val tooNew = assertFailsWith<ProjectFormatException> {
            ProjectDocument.fromJson("""{"format_version":24}""")
        }
        assertEquals(
            "工程由更新版本的 PIE-Block 创建（格式 24），请升级后再打开（本版本支持 17–23）",
            tooNew.message,
        )
        // Dart `(j['format_version'] as num?)?.toInt()`：小数版本号先截断。
        val decimalVersion = assertFailsWith<ProjectFormatException> {
            ProjectDocument.fromJson("""{"format_version":16.9}""")
        }
        assertEquals(
            "工程格式版本 16 过旧，请使用 PIE-Block 1.7 或更新版本打开（本版本支持 17–23）",
            decimalVersion.message,
        )
    }

    @Test
    fun oldestSupportedVersionIsConfigurableAndUsedInMessage() {
        val error = assertFailsWith<ProjectFormatException> {
            ProjectDocument.fromJson("""{"format_version":17}""", oldestSupportedFormatVersion = 20)
        }
        assertEquals(
            "工程格式版本 17 过旧，请使用 PIE-Block 1.7 或更新版本打开（本版本支持 20–23）",
            error.message,
        )
        // 17 在默认区间内可读入。
        val document = ProjectDocument.fromJson("""{"format_version":17}""")
        assertEquals(17, document.sourceFormatVersion)
    }

    @Test
    fun rejectsNonObjectAndMalformedJson() {
        assertEquals(
            "项目文件不是有效的 JSON 对象",
            assertFailsWith<ProjectFormatException> { ProjectDocument.fromJson("[1,2]") }.message,
        )
        assertFailsWith<ProjectFormatException> { ProjectDocument.fromJson("{") }
        assertFailsWith<ProjectFormatException> { ProjectDocument.fromJson("") }
    }

    @Test
    fun constantsMatchFlutter() {
        assertEquals(23, CURRENT_FORMAT_VERSION)
        assertEquals(17, OLDEST_SUPPORTED_FORMAT_VERSION)
        assertEquals(CURRENT_FORMAT_VERSION, ProjectDocument.create(ProjectKind.Infantry).sourceFormatVersion)
    }

    // ------------------------------------------------------------------ 读取与写出

    @Test
    fun readsInfantryConfig() {
        val document = ProjectDocument.fromJson(hospitalInfantryJson())
        assertEquals(ProjectKind.Infantry, document.kind)
        assertEquals("2026-01-01T00:00:00.000Z", document.createdAt)
        val config = document.infantryConfig!!
        assertEquals(36, config.remote.channel)
        assertEquals(100, config.remote.deadzone)
        assertTrue(config.chassis.enabled)
        assertEquals(6000, config.chassis.normalSpeed)
        assertEquals("P60", config.feederPin)
        assertEquals(1, config.yawActuators.size)
        assertEquals(DriveType.Servo, config.yawActuators.single().drive)
        assertEquals("MP74", config.yawActuators.single().pin)
        // 缺失的 pitch 解析为空列表（不套用构造函数默认的 1 个空执行器）。
        assertTrue(config.pitchActuators.isEmpty())
        assertTrue(config.zeroEnabled)
        assertEquals(100, config.yawSensitivity)
        assertEquals(100, config.pitchSensitivity)
    }

    @Test
    fun missingKindFallsBackToInfantryAndUnknownKindIgnored() {
        for (text in listOf("""{"format_version":23}""", """{"format_version":23,"project_kind":"car"}""")) {
            val document = ProjectDocument.fromJson(text)
            assertEquals(ProjectKind.Infantry, document.kind, text)
            assertEquals("remote", document.guideProgress.currentStepId)
        }
    }

    @Test
    fun guideProgressDefaultsFollowKindAndPreserveExplicitValues() {
        assertEquals("tests", ProjectDocument.fromJson("""{"format_version":23,"project_kind":"debug"}""").guideProgress.currentStepId)
        assertEquals("music", ProjectDocument.fromJson("""{"format_version":23,"project_kind":"music"}""").guideProgress.currentStepId)

        val document = ProjectDocument.fromJson(
            """
            {"format_version":23,"project_kind":"debug","guide_progress":{
              "current_step_id":"review","visited_step_ids":["tests","review"]}}
            """.trimIndent(),
        )
        assertEquals("review", document.guideProgress.currentStepId)
        assertEquals(listOf("tests", "review"), document.guideProgress.visitedStepIds)

        // 空列表原样保留（Dart `as List? ?? [first]` 只在缺失/为 null 时回退）。
        val empty = ProjectDocument.fromJson(
            """{"format_version":23,"guide_progress":{"visited_step_ids":[]}}""",
        )
        assertTrue(empty.guideProgress.visitedStepIds.isEmpty())
    }

    @Test
    fun timestampsAreNormalizedLikeDart() {
        // 带偏移的时间换算成 UTC。
        val offset = ProjectDocument.fromJson(
            """{"format_version":23,"created_at":"2026-01-01T08:00:00+08:00"}""",
        )
        assertEquals("2026-01-01T00:00:00.000Z", offset.createdAt)
        // Dart 的 updated_at 缺失时回退到 now（不是沿用 created_at）。
        assertTrue(offset.updatedAt.endsWith("Z"))
        assertNotEquals(offset.createdAt, offset.updatedAt)
        // 微秒精度保留 6 位小数。
        val micros = ProjectDocument.fromJson(
            """{"format_version":23,"created_at":"2026-01-01T00:00:00.123456Z"}""",
        )
        assertEquals("2026-01-01T00:00:00.123456Z", micros.createdAt)
        // 无时区的时间按 Dart 本地时间口径输出（不带 Z）。
        val local = ProjectDocument.fromJson(
            """{"format_version":23,"created_at":"2026-01-01T08:00:00"}""",
        )
        assertEquals("2026-01-01T08:00:00.000", local.createdAt)
        // 无法解析时回退到当前时间（形如 ...Z）。
        val invalid = ProjectDocument.fromJson("""{"format_version":23,"created_at":"not-a-time"}""")
        assertTrue(invalid.createdAt.endsWith("Z"), invalid.createdAt)
    }

    @Test
    fun createdDocumentUsesCurrentFormatAndSameTimestamps() {
        for (kind in ProjectKind.entries) {
            val document = ProjectDocument.create(kind)
            assertEquals(kind, document.kind)
            assertEquals(CURRENT_FORMAT_VERSION, document.sourceFormatVersion)
            assertEquals(document.createdAt, document.updatedAt)
            assertTrue(document.createdAt.endsWith("Z"), document.createdAt)
            assertEquals(kind.firstStepId, document.guideProgress.currentStepId)
            assertEquals(listOf(kind.firstStepId), document.guideProgress.visitedStepIds)
            assertEquals(kind, document.config.kind)
            assertFalse(document.needsMigration())
            assertSame(document, document.migratedToCurrentFormat(), "当前格式无需迁移")
            // 默认文档可立即写回并重新读入。
            assertEquals(document.toJson(), ProjectDocument.fromJson(document.toFileText()).toJson())
        }
    }

    @Test
    fun createdDocumentWithFixedTimestampIsCanonical() {
        val first = ProjectDocument.create(ProjectKind.Infantry, "2026-01-01T00:00:00.000Z")
        val second = ProjectDocument.create(ProjectKind.Infantry, "2026-01-01T00:00:00.000Z")
        assertEquals(first, second, "固定时间戳的默认文档应可重复")
        assertEquals("2026-01-01T00:00:00.000Z", first.createdAt)
    }

    @Test
    fun copyWithRefreshesUpdatedAtOnly() {
        val document = ProjectDocument.fromJson(hospitalInfantryJson())
        val progress = GuideProgress("mechanism", listOf("remote", "mechanism"))
        val copy = document.copyWith(guideProgress = progress)
        assertEquals(document.createdAt, copy.createdAt)
        assertNotEquals(document.updatedAt, copy.updatedAt)
        assertTrue(copy.updatedAt.endsWith("Z"))
        assertEquals(progress, copy.guideProgress)
        assertSame(document.config, copy.config)
    }

    @Test
    fun migratedToCurrentFormatMarksOldDocuments() {
        val document = ProjectDocument.fromJson(
            """{"format_version":17,"updated_at":"2020-01-01T00:00:00.000Z"}""",
        )
        assertEquals(17, document.sourceFormatVersion)
        assertTrue(document.needsMigration())
        val migrated = document.migratedToCurrentFormat()
        assertEquals(CURRENT_FORMAT_VERSION, migrated.sourceFormatVersion)
        assertFalse(migrated.needsMigration())
        assertEquals(document.updatedAt, migrated.updatedAt)
        assertEquals(document.toJson(), migrated.toJson())
    }

    @Test
    fun saveTextUsesLfAndUtf8() {
        val text = ProjectDocument.fromJson(hospitalInfantryJson()).toFileText()
        assertTrue(text.endsWith("}\n"), "保存文本末尾应有换行")
        assertTrue('\r' !in text, "保存文本应为 LF 换行")
        assertTrue(text.contains("\n  \"format_version\": 23"), text)
    }

    @Test
    fun nameFromOldFormatsIsIgnoredOnWrite() {
        val document = ProjectDocument.fromJson(
            """{"format_version":17,"name":"模板工程","config":{"feeder_pin":"P60"}}""",
        )
        assertEquals(ProjectKind.Infantry, document.kind)
        assertFalse(document.toJson().contains("\"name\""), "格式 23 不写项目名（由文件名派生）")
        assertEquals("P60", document.infantryConfig!!.feederPin)
    }

    // ------------------------------------------------------------------ 逐项迁移语义

    @Test
    fun debugTestItemLegacyDirectionFoldsIntoSign() {
        val document = ProjectDocument.fromJson(
            """
            {
              "format_version": 18,
              "project_kind": "debug",
              "config": {"tests": [
                {"pin": "P60", "drive_type": "motor", "direction": "reverse", "value": 5000},
                {"pin": "P64", "drive_type": "friction", "direction": "reverse", "value": 700},
                {"pin": "MP03", "drive_type": "servo", "direction": "forward", "value": 45}
              ]}
            }
            """.trimIndent(),
        )
        val tests = document.debugConfig!!.tests
        val p60 = tests.single { it.pin == "P60" }
        assertEquals(-5000, p60.value)
        // 摩擦轮项方向不参与数值正负。
        assertEquals(700, tests.single { it.pin == "P64" }.value)
        assertEquals(45, tests.single { it.pin == "MP03" }.value)
        // 写出的测试项不再有 direction 字段；缺失的引脚自动补默认项。
        val json = document.toJson()
        assertFalse(json.contains("\"direction\""), json)
        assertEquals(DEBUG_PINS.size, tests.size)
        assertTrue(tests.all { it.id == null })
    }

    @Test
    fun actionParameterFoldsLegacyDirectionOnlyForSignedModes() {
        val document = ProjectDocument.fromJson(
            """
            {
              "format_version": 18,
              "project_kind": "engineer",
              "config": {"modes": [{"id": "m1", "actions": [
                {"id": "a1", "key": "A", "pin": "P60", "direction": "reverse", "mode": "single", "parameter": 5},
                {"id": "a2", "key": "B", "pin": "P62", "direction": "reverse", "mode": "speed", "parameter": 6000},
                {"id": "a3", "key": "C", "pin": "P64", "direction": "reverse", "mode": "frictionAxis", "parameter": 50},
                {"id": "a4", "key": "D", "pin": "P66", "direction": "reverse", "mode": "frictionStep", "parameter": 10},
                {"id": "a5", "key": "E", "pin": "P74", "direction": "reverse", "mode": "direct", "parameter": 45.5}
              ]}]}
            }
            """.trimIndent(),
        )
        val actions = document.engineerConfig!!.modes.single().actions
        assertEquals(NumberValue.Integer(-5), actions.single { it.id == "a1" }.parameter)
        // speed 模式原本忽略方向，参数保持正数。
        assertEquals(NumberValue.Integer(6000), actions.single { it.id == "a2" }.parameter)
        // frictionAxis 也不在折算集合内。
        assertEquals(NumberValue.Integer(50), actions.single { it.id == "a3" }.parameter)
        assertEquals(NumberValue.Integer(-10), actions.single { it.id == "a4" }.parameter)
        // 小数参数保留浮点形态。
        assertEquals(NumberValue.Decimal(-45.5), actions.single { it.id == "a5" }.parameter)
        val json = document.toJson()
        // 写出的动作没有 direction 字段，参数写成带符号数值。
        val configJson = JsonParser.parseObject(json).objectOrEmpty("config")
        val actionJson = configJson.arrayOrEmpty("modes").objects().single().arrayOrEmpty("actions").objects()
        assertTrue(actionJson.all { !it.containsKey("direction") }, json)
        assertTrue(json.contains("\"parameter\": -5"), json)
        assertTrue(json.contains("\"parameter\": -45.5"), json)
    }

    @Test
    fun actionTablesDefaultsAndWrapMigration() {
        // 17 → 18：缺失 action_tables 读入为空表，写回时不凭空增加字段。
        val document = ProjectDocument.fromJson(
            """
            {
              "format_version": 17,
              "project_kind": "engineer",
              "config": {"modes": [{"id": "m1"}]}
            }
            """.trimIndent(),
        )
        val mode = document.engineerConfig!!.modes.single()
        assertTrue(mode.actionTables.isEmpty())
        assertFalse(document.toJson().contains("action_tables"), "空动作表不应写出 action_tables")

        // 21 → 22：缺失 wrap 缺省 true；显式 false 保留。
        val tables = ProjectDocument.fromJson(
            """
            {
              "format_version": 21,
              "project_kind": "engineer",
              "config": {"modes": [{"id": "m1", "action_tables": [
                {"id": "t1", "key": "A", "rows": [{"pin": "P60", "values": [0, 10]}]},
                {"id": "t2", "key": "B", "wrap": false, "rows": []}
              ]}]}
            }
            """.trimIndent(),
        ).engineerConfig!!.modes.single().actionTables
        assertTrue(tables.single { it.id == "t1" }.wrap)
        assertFalse(tables.single { it.id == "t2" }.wrap)
        assertEquals(listOf(0, 10), tables.single { it.id == "t1" }.rows.single().values)
    }

    @Test
    fun sensitivityFieldsDefaultToHundredForOldFormats() {
        val document = ProjectDocument.fromJson(
            """
            {
              "format_version": 22,
              "project_kind": "infantry",
              "config": {"chassis": {"enabled": true}, "yaw": [], "pitch": []}
            }
            """.trimIndent(),
        )
        val infantry = document.infantryConfig!!
        assertEquals(100, infantry.yawSensitivity)
        assertEquals(100, infantry.pitchSensitivity)
        assertEquals(100, infantry.chassis.turnSensitivity)
        assertTrue(infantry.yawActuators.isEmpty())

        val explicit = ProjectDocument.fromJson(
            """
            {
              "format_version": 23,
              "project_kind": "infantry",
              "config": {"yaw_sensitivity": 80, "pitch_sensitivity": 60,
                "chassis": {"turn_sensitivity": 50}}
            }
            """.trimIndent(),
        ).infantryConfig!!
        assertEquals(80, explicit.yawSensitivity)
        assertEquals(60, explicit.pitchSensitivity)
        assertEquals(50, explicit.chassis.turnSensitivity)
    }

    @Test
    fun pinNotesDefaultEmptyForOldFormats() {
        // 19 → 20：旧档没有 pin_notes，读入为空；写回时为空则省略。
        val old = ProjectDocument.fromJson(
            """
            {"format_version":19,"project_kind":"engineer","config":{"pwm":{}}}
            """.trimIndent(),
        )
        assertTrue(old.engineerConfig!!.pwm.pinNotes.isEmpty())
        assertFalse(old.toJson().contains("pin_notes"), old.toJson())

        val withNotes = ProjectDocument.fromJson(
            """
            {"format_version":23,"project_kind":"engineer","config":{"pwm":{"pin_notes":{
              "MP03":"  工程一级舵机  ","P60":""}}}}
            """.trimIndent(),
        ).engineerConfig!!.pwm.pinNotes
        assertEquals("工程一级舵机", withNotes["MP03"], "备注应去掉首尾空白")
        assertNull(withNotes["P60"], "空备注不应写进存档")
    }

    @Test
    fun musicTempoAndTimeSignatureEventsPreserveExplicitEmptyLists() {
        // Dart fromJson 总是传入列表（缺失时是空列表），空列表原样保留——不回退默认事件。
        val empty = ProjectDocument.fromJson(
            """{"format_version":23,"project_kind":"music","config":{}}""",
        ).musicConfig!!
        assertTrue(empty.tempoEvents.isEmpty())
        assertTrue(empty.timeSignatureEvents.isEmpty())
        assertTrue(empty.notes.isEmpty())
        // 构造函数默认值仍提供 480 四四拍的初始事件。
        val defaults = MusicConfig()
        assertEquals(1, defaults.tempoEvents.size)
        assertEquals(500_000, defaults.tempoEvents.single().microsecondsPerQuarter)
        assertEquals(1, defaults.timeSignatureEvents.size)
        assertEquals(4, defaults.timeSignatureEvents.single().numerator)
    }

    @Test
    fun musicConfigTypedFields() {
        val music = ProjectDocument.fromJson(
            """
            {"format_version":23,"project_kind":"music","config":{
              "ticks_per_quarter": 96, "source_name": "x.mid", "track_name": "小星星",
              "notes": [{"id":"n1","pitch":60,"start_tick":0,"duration_ticks":96}],
              "overlap_mode": "lowest", "new_note_interrupts": false,
              "key_signature_fifths": -2
            }}
            """.trimIndent(),
        ).musicConfig!!
        assertEquals(96, music.ticksPerQuarter)
        assertEquals("x.mid", music.sourceName)
        assertEquals("小星星", music.trackName)
        assertEquals(96, music.notes.single().endTick)
        assertEquals(MusicOverlapMode.Lowest, music.overlapMode)
        assertFalse(music.newNoteInterrupts)
        assertEquals(-2, music.keySignatureFifths)
    }

    @Test
    fun unknownEnumValuesFallBackLikeDart() {
        val infantry = ProjectDocument.fromJson(
            """
            {"format_version":23,"project_kind":"infantry","config":{
              "feeder_direction":"sideways","arrow_behavior":"jump","friction_mode":"laser",
              "yaw":[{"drive":"stepper"}]}}
            """.trimIndent(),
        ).infantryConfig!!
        assertNull(infantry.feederDirection)
        assertNull(infantry.arrowBehavior)
        assertNull(infantry.frictionMode)
        assertNull(infantry.yawActuators.single().drive)
    }

    @Test
    fun numbersAreTruncatedLikeDartToInt() {
        val document = ProjectDocument.fromJson(
            """
            {"format_version":23,"project_kind":"infantry","config":{
              "remote":{"channel":36.9,"deadzone":-2.7},
              "chassis":{"normal_speed":5999.99},
              "trigger_speed":6000.0
            }}
            """.trimIndent(),
        )
        val config = document.infantryConfig!!
        assertEquals(36, config.remote.channel)
        assertEquals(-2, config.remote.deadzone)
        assertEquals(5999, config.chassis.normalSpeed)
        assertEquals(6000, config.triggerSpeed)
    }

    @Test
    fun readWriteIsIdempotentForAllKinds() {
        val sources = listOf(hospitalInfantryJson()) +
            listOf(ProjectKind.Debug, ProjectKind.Music, ProjectKind.Engineer).map {
                ProjectDocument.create(it, "2026-01-01T00:00:00.000Z").toJson()
            }
        for (source in sources) {
            val document = ProjectDocument.fromJson(source)
            val first = document.toJson()
            val second = ProjectDocument.fromJson(first).toJson()
            assertEquals(first, second, "重复读写应稳定：${document.kind}")
            assertEquals(document.toJsonValue(), ProjectDocument.fromJson(first).toJsonValue())
        }
    }
}
